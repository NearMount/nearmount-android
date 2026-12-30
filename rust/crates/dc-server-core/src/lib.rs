use std::collections::HashMap;
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex as StdMutex, OnceLock, RwLock};
use std::time::Duration;
use subtle::ConstantTimeEq;
use tokio::sync::Notify;

use dc_discovery::DiscoveryHandle;
use dc_identity::Identity;
use dc_protocol::{FileMetadata, Message, Payload, Request, Response};
use dc_transport::{SecureChannel, SessionCodes, Transport};
use tracing::{error, info, warn};

/// Connections currently being served (shown in the phone UI).
static ACTIVE_CONNECTIONS: AtomicUsize = AtomicUsize::new(0);

pub fn active_connections() -> usize {
    ACTIVE_CONNECTIONS.load(Ordering::Relaxed)
}

struct ConnectionGuard;

impl Drop for ConnectionGuard {
    fn drop(&mut self) {
        ACTIVE_CONNECTIONS.fetch_sub(1, Ordering::Relaxed);
    }
}

/// What the peer is asking for.
/// - Quick mode: `verification_code` is derived from the TLS session on both
///   ends (never sent over the wire) and shown on the phone for comparison.
/// - Secure mode: `code_hash` identifies the code the phone user must enter;
///   the random long session key is wrapped with that code and the TLS exporter.
#[derive(Clone, Debug)]
pub struct AccessRequest {
    pub client_id: String,
    pub client_name: String,
    pub verification_code: String,
    pub code_hash: Option<String>,
    pub auto_connect: bool,
}

#[derive(Clone, Debug)]
pub enum ApprovalDecision {
    Deny,
    Allow { trust: bool },
    /// Secure mode: the user entered the code; it unwraps the long data key.
    AllowWithCode { code: String, trust: bool },
}

pub type Approval = Arc<dyn Fn(AccessRequest) -> ApprovalDecision + Send + Sync>;

fn clean_client_name(name: &str) -> String {
    name.replace(['\t', '\r', '\n'], " ")
        .trim()
        .chars()
        .take(80)
        .collect::<String>()
        .trim()
        .to_string()
}

/// File access used for private server state. Android supplies an
/// AndroidKeyStore-backed AES-GCM implementation through JNI; desktop tests
/// use the plain filesystem implementation.
pub trait SecureFiles: Send + Sync {
    fn read_text(&self, path: &Path) -> std::io::Result<String>;
    fn write_text(&self, path: &Path, text: &str) -> std::io::Result<()>;
}

pub struct PlainFiles;

impl SecureFiles for PlainFiles {
    fn read_text(&self, path: &Path) -> std::io::Result<String> {
        std::fs::read_to_string(path)
    }

    fn write_text(&self, path: &Path, text: &str) -> std::io::Result<()> {
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::fs::write(path, text)
    }
}

/// Client identities explicitly trusted from the phone approval sheet.
/// The store keeps the client's display name alongside its identity; legacy
/// ID-only files remain readable and receive a name on the next connection.
pub struct TrustedClients {
    path: PathBuf,
    clients: RwLock<HashMap<String, String>>,
    files: Arc<dyn SecureFiles>,
}

impl TrustedClients {
    pub fn new(path: PathBuf) -> Self {
        Self::with_store(path, Arc::new(PlainFiles))
    }

    pub fn with_store(path: PathBuf, files: Arc<dyn SecureFiles>) -> Self {
        let clients = files
            .read_text(&path)
            .map(|text| {
                text.lines()
                    .filter_map(|line| {
                        let line = line.trim();
                        if line.is_empty() {
                            return None;
                        }
                        let (id, name) = match line.split_once('\t') {
                            Some((id, name)) => (id.trim(), clean_client_name(name)),
                            None => (line, String::new()),
                        };
                        if id.is_empty() {
                            None
                        } else {
                            Some((id.to_string(), name))
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        Self {
            path,
            clients: RwLock::new(clients),
            files,
        }
    }

    pub fn contains(&self, id: &str) -> bool {
        self.clients
            .read()
            .map(|clients| clients.contains_key(id))
            .unwrap_or(false)
    }

    pub fn name(&self, id: &str) -> Option<String> {
        self.clients.read().ok()?.get(id).cloned()
    }

    pub fn add(&self, id: &str, name: &str) {
        let id = id.trim();
        if id.is_empty() {
            return;
        }
        let Ok(mut clients) = self.clients.write() else {
            return;
        };
        let name = clean_client_name(name);
        if clients.get(id).map(|current| current == &name).unwrap_or(false) {
            return;
        }
        clients.insert(id.to_string(), name);
        self.save(&clients);
    }

    /// Refreshes the display name of an already trusted client without
    /// changing its trust state. Unknown identities are left untouched.
    pub fn update_name(&self, id: &str, name: &str) {
        let id = id.trim();
        let known = self.contains(id);
        if known {
            self.add(id, name);
        }
    }

    /// Removes a remembered client so future connections require approval again.
    pub fn remove(&self, id: &str) {
        let Ok(mut clients) = self.clients.write() else {
            return;
        };
        if clients.remove(id).is_none() {
            return;
        }
        self.save(&clients);
    }

    pub fn path(&self) -> &Path {
        &self.path
    }

    fn save(&self, clients: &HashMap<String, String>) {
        let mut entries: Vec<_> = clients.iter().collect();
        entries.sort_by(|a, b| a.0.cmp(b.0));
        let text: String = entries
            .into_iter()
            .map(|(id, name)| {
                if name.is_empty() {
                    format!("{id}\n")
                } else {
                    format!("{id}\t{name}\n")
                }
            })
            .collect();
        if let Err(error) = self.files.write_text(&self.path, &text) {
            warn!("could not save trusted clients to {}: {error}", self.path.display());
        }
    }
}

pub struct ServerConfig {
    pub storage_path: PathBuf,
    /// Private app state directory holding identity, TLS key and trusted clients.
    pub state_path: PathBuf,
    pub device_name: String,
    pub port: u16,
    /// Absolute protocol paths that must be refused even when the OS allows
    /// them (Android keeps /Android/data and /Android/obb out of reach).
    pub denied_prefixes: Vec<String>,
    /// None keeps the old auto-accept behaviour (desktop/tests).
    pub approval: Option<Approval>,
    pub trusted: Arc<TrustedClients>,
    /// Storage codec for identity, TLS key and trusted clients.
    pub files: Arc<dyn SecureFiles>,
}

/// Handle used by the host (Android JNI / tests) to stop sharing cleanly:
/// active QUIC connections receive the terminal "sharing stopped" close frame
/// so clients can unmount immediately instead of waiting for a timeout.
#[derive(Clone, Default)]
pub struct ServerControl {
    stopping: Arc<AtomicBool>,
    shutdown: Arc<Notify>,
    connections: Arc<StdMutex<HashMap<u64, quinn::Connection>>>,
    next_id: Arc<AtomicU64>,
}

impl ServerControl {
    pub fn stop(&self) {
        self.stopping.store(true, Ordering::SeqCst);
        self.shutdown.notify_one();
        self.close_connections();
    }

    fn is_stopping(&self) -> bool {
        self.stopping.load(Ordering::SeqCst)
    }

    fn track(&self, connection: quinn::Connection) -> u64 {
        let id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let mut connections = self
            .connections
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        connections.insert(id, connection);
        id
    }

    fn untrack(&self, id: u64) {
        let mut connections = self
            .connections
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        connections.remove(&id);
    }

    fn close_connections(&self) {
        let connections: Vec<quinn::Connection> = {
            let guard = self
                .connections
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner());
            guard.values().cloned().collect()
        };
        for connection in connections {
            dc_transport::close_sharing_stopped(&connection);
        }
    }
}

struct TrackedConnection {
    control: ServerControl,
    id: u64,
}

impl Drop for TrackedConnection {
    fn drop(&mut self) {
        self.control.untrack(self.id);
    }
}

pub async fn start_server(config: ServerConfig, control: ServerControl) -> anyhow::Result<()> {
    info!("Starting NearMount server on port {}", config.port);

    let identity_dir = config.state_path.join(".nearmount");
    if !identity_dir.exists() {
        std::fs::create_dir_all(&identity_dir)?;
    }
    let identity_path = identity_dir.join("identity.json");
    let identity: Identity = if identity_path.exists() {
        let data = config.files.read_text(&identity_path)?;
        serde_json::from_str(&data)?
    } else {
        let identity = Identity::generate();
        let data = serde_json::to_string(&identity)?;
        config.files.write_text(&identity_path, &data)?;
        identity
    };
    let device_id = hex::encode(&identity.public_key);

    // Keep the TLS key stable so clients can pin the public key; only the
    // certificate is re-issued (new serial/validity) on every start.
    let key_path = identity_dir.join("tls-key.pem");
    let key_pair = if key_path.exists() {
        let pem = config.files.read_text(&key_path)?;
        rcgen::KeyPair::from_pem(&pem)?
    } else {
        let generated = rcgen::KeyPair::generate()?;
        let pem = generated.serialize_pem();
        config.files.write_text(&key_path, &pem)?;
        generated
    };
    let cert = rcgen::CertificateParams::new(vec!["nearmount".to_string()])?
        .self_signed(&key_pair)?;
    let cert_der = rustls::pki_types::CertificateDer::from(cert.der().to_vec());
    let key_der = rustls::pki_types::PrivateKeyDer::Pkcs8(
        rustls::pki_types::PrivatePkcs8KeyDer::from(key_pair.serialize_der()),
    );

    let addr = std::net::SocketAddr::new(
        std::net::IpAddr::V4(std::net::Ipv4Addr::UNSPECIFIED),
        config.port,
    );
    let transport = Transport::new_server(addr, cert_der, key_der)?;
    info!("QUIC server listening on {}", addr);

    // Private unicast discovery is optional; direct IP connect still works.
    let discovery = match DiscoveryHandle::register_service(
        &config.device_name,
        &identity,
        config.port,
    ) {
        Ok(handle) => {
            info!(
                "Private unicast discovery active: {} ({})",
                config.device_name, device_id
            );
            Some(handle)
        }
        Err(e) => {
            warn!("Private discovery failed (direct IP connect still works): {e}");
            None
        }
    };

    let denied = Arc::new(config.denied_prefixes.clone());
    let approval = config.approval.clone();
    let trusted = config.trusted.clone();
    while !control.is_stopping() {
        let incoming = tokio::select! {
            biased;
            _ = control.shutdown.notified() => break,
            incoming = transport.accept() => incoming,
        };
        let Some(incoming) = incoming else { break };
        if control.is_stopping() {
            break;
        }
        let storage_path = config.storage_path.clone();
        let denied = denied.clone();
        let approval = approval.clone();
        let trusted = trusted.clone();
        let connection_control = control.clone();
        tokio::spawn(async move {
            match incoming.await {
                Ok(conn) => {
                    ACTIVE_CONNECTIONS.fetch_add(1, Ordering::Relaxed);
                    let _guard = ConnectionGuard;
                    let id = connection_control.track(conn.clone());
                    let _tracked = TrackedConnection {
                        control: connection_control.clone(),
                        id,
                    };
                    if connection_control.is_stopping() {
                        dc_transport::close_sharing_stopped(&conn);
                    }
                    info!("New connection from {}", conn.remote_address());
                    if let Err(e) =
                        handle_connection(conn, storage_path, denied, approval, trusted).await
                    {
                        warn!("Connection closed: {e}");
                    }
                }
                Err(e) => {
                    error!("Incoming connection error: {e}");
                }
            }
        });
    }

    control.close_connections();
    // Stop advertising immediately and give QUIC a moment to flush the close
    // frames before the endpoint is dropped.
    drop(discovery);
    let _ = tokio::time::timeout(
        Duration::from_millis(750),
        transport.endpoint().wait_idle(),
    )
    .await;
    info!("NearMount server stopped");
    Ok(())
}

async fn handle_connection(
    conn: quinn::Connection,
    storage_path: PathBuf,
    denied: Arc<Vec<String>>,
    approval: Option<Approval>,
    trusted: Arc<TrustedClients>,
) -> anyhow::Result<()> {
    let codes = SessionCodes::derive(&conn)?;
    let approved = Arc::new(AtomicBool::new(approval.is_none()));
    let secure: Arc<OnceLock<SecureChannel>> = Arc::new(OnceLock::new());
    loop {
        let (mut send, mut recv) = conn.accept_bi().await?;
        let storage_path = storage_path.clone();
        let denied = denied.clone();
        let approval = approval.clone();
        let trusted = trusted.clone();
        let approved = approved.clone();
        let secure = secure.clone();
        let codes = codes.clone();
        let secure_conn = conn.clone();
        tokio::spawn(async move {
            loop {
                let channel = secure.get();
                match dc_transport::recv_message(&mut recv, channel).await {
                    Ok(msg) => {
                        let mut pending_secure = None;
                        let response_payload = match msg.payload {
                            Payload::Request(Request::Access {
                                client_id,
                                client_name,
                                auto_connect,
                                secure: secure_access,
                            }) => {
                                let known = trusted.contains(&client_id);
                                let silent = secure_access.is_none() && known;
                                if known {
                                    trusted.update_name(&client_id, &client_name);
                                }
                                let decision = if silent {
                                    ApprovalDecision::Allow { trust: false }
                                } else {
                                    let request = AccessRequest {
                                        client_id: client_id.clone(),
                                        client_name: client_name.clone(),
                                        verification_code: if secure_access.is_none() {
                                            codes.verification_code().to_string()
                                        } else {
                                            String::new()
                                        },
                                        code_hash: secure_access
                                            .as_ref()
                                            .map(|access| access.code_hash.clone()),
                                        auto_connect,
                                    };
                                    match approval.clone() {
                                        Some(handler) => {
                                            tokio::task::spawn_blocking(move || handler(request))
                                                .await
                                                .unwrap_or(ApprovalDecision::Deny)
                                        }
                                        None if secure_access.is_none() => {
                                            ApprovalDecision::Allow { trust: false }
                                        }
                                        None => ApprovalDecision::Deny,
                                    }
                                };
                                let trust_requested = match &decision {
                                    ApprovalDecision::Allow { trust }
                                    | ApprovalDecision::AllowWithCode { trust, .. } => *trust,
                                    ApprovalDecision::Deny => false,
                                };
                                let mut granted = false;
                                match (secure_access, decision) {
                                    (
                                        Some(access),
                                        ApprovalDecision::AllowWithCode { code, .. },
                                    ) => {
                                        let expected = access.code_hash.to_ascii_lowercase();
                                        let actual = dc_transport::pairing_code_hash(&code);
                                        let code_ok = actual.len() == expected.len()
                                            && actual
                                                .as_bytes()
                                                .ct_eq(expected.as_bytes())
                                                .into();
                                        if !code_ok {
                                            warn!(
                                                "Secure access denied: code does not match"
                                            );
                                        } else {
                                            match dc_transport::unwrap_secure_key(
                                                &secure_conn,
                                                &code,
                                                &access.wrapped_key,
                                            ) {
                                                Ok(key) => match SecureChannel::from_key(&key) {
                                                    Ok(channel) => {
                                                        pending_secure = Some(channel);
                                                        granted = true;
                                                    }
                                                    Err(error) => warn!(
                                                        "Secure channel setup failed: {error}"
                                                    ),
                                                },
                                                Err(error) => {
                                                    warn!(
                                                        "Secure key unwrap failed: {error}"
                                                    );
                                                }
                                            }
                                        }
                                    }
                                    (None, ApprovalDecision::Allow { .. })
                                    | (None, ApprovalDecision::AllowWithCode { .. }) => {
                                        match codes.secure_channel() {
                                            Ok(channel) => {
                                                pending_secure = Some(channel);
                                                granted = true;
                                            }
                                            Err(error) => {
                                                warn!("Session channel setup failed: {error}");
                                            }
                                        }
                                    }
                                    (Some(_), _) => {
                                        warn!("Secure access denied by the device");
                                    }
                                    (None, ApprovalDecision::Deny) => {}
                                }
                                if granted && trust_requested {
                                    trusted.add(&client_id, &client_name);
                                }
                                // Access decision is readable before the channel is
                                // activated; every following message uses the long key.
                                approved.store(granted, Ordering::SeqCst);
                                Response::AccessDecision { granted }
                            }
                            Payload::Request(_req) if !approved.load(Ordering::SeqCst) => {
                                Response::Error("Access not approved".to_string())
                            }
                            Payload::Request(req) => {
                                handle_request(req, &storage_path, &denied).await
                            }
                            _ => Response::Error("Invalid payload type".to_string()),
                        };

                        let response_msg = Message {
                            id: msg.id,
                            payload: Payload::Response(response_payload),
                        };

                        if let Err(e) =
                            dc_transport::send_message(&mut send, &response_msg, secure.get()).await
                        {
                            warn!("Failed to send response: {e}");
                            break;
                        }
                        if let Some(channel) = pending_secure {
                            let _ = secure.set(channel);
                        }
                    }
                    Err(e) => {
                        warn!("Stream closed: {e}");
                        break;
                    }
                }
            }
        });
    }
}

/// Maps a protocol path ("/a/b") onto the shared root without allowing `..`
/// or absolute path components to escape it.
fn resolve(root: &Path, path: &str) -> Option<PathBuf> {
    let relative = Path::new(path);
    let mut out = root.to_path_buf();
    for component in relative.components() {
        match component {
            Component::Normal(part) => out.push(part),
            Component::RootDir | Component::CurDir => {}
            Component::ParentDir | Component::Prefix(_) => return None,
        }
    }
    Some(out)
}

async fn metadata_of(path: &Path, name: String) -> std::io::Result<FileMetadata> {
    let meta = tokio::fs::metadata(path).await?;
    Ok(FileMetadata {
        name,
        size: meta.len(),
        is_dir: meta.is_dir(),
        created: meta.created().ok().map(Into::into),
        modified: meta.modified().ok().map(Into::into),
        permissions: 0,
    })
}

#[cfg(unix)]
fn volume_stats(root: &Path) -> Option<(u64, u64)> {
    use std::ffi::CString;
    use std::os::unix::ffi::OsStrExt;

    let path = CString::new(root.as_os_str().as_bytes()).ok()?;
    unsafe {
        let mut stat: libc::statvfs = std::mem::zeroed();
        if libc::statvfs(path.as_ptr(), &mut stat) != 0 {
            return None;
        }
        let block = if stat.f_frsize != 0 {
            stat.f_frsize as u64
        } else {
            stat.f_bsize as u64
        };
        Some((stat.f_blocks as u64 * block, stat.f_bavail as u64 * block))
    }
}

#[cfg(not(unix))]
fn volume_stats(_root: &Path) -> Option<(u64, u64)> {
    None
}

fn display_name(path: &Path) -> String {
    path.file_name()
        .and_then(|n| n.to_str())
        .filter(|n| !n.is_empty())
        .unwrap_or("storage")
        .to_string()
}

/// Returns the protocol path of a request, if it carries one.
fn request_path(req: &Request) -> Option<&str> {
    match req {
        Request::ListDir { path }
        | Request::ReadFile { path, .. }
        | Request::WriteFile { path, .. }
        | Request::Stat { path }
        | Request::SetFileSize { path, .. }
        | Request::CreateDir { path }
        | Request::Delete { path } => Some(path),
        Request::Rename { old_path, .. } => Some(old_path),
        Request::VolumeInfo | Request::Access { .. } => None,
    }
}

fn is_denied(path: &str, denied: &[String]) -> bool {
    denied.iter().any(|prefix| {
        path.eq_ignore_ascii_case(prefix)
            || path
                .to_ascii_lowercase()
                .starts_with(&format!("{}/", prefix.to_ascii_lowercase()))
    })
}

async fn handle_request(req: Request, root: &Path, denied: &[String]) -> Response {
    if let Some(path) = request_path(&req) {
        if is_denied(path, denied) {
            return Response::Error(format!(
                "Access denied: {path} is protected by Android"
            ));
        }
    }
    if let Request::Rename { new_path, .. } = &req {
        if is_denied(new_path, denied) {
            return Response::Error(format!(
                "Access denied: {new_path} is protected by Android"
            ));
        }
    }

    match req {
        Request::Access { .. } => Response::Error("Access request handled by the connection gate".into()),
        Request::VolumeInfo => match volume_stats(root) {
            Some((total, free)) => Response::Volume { total, free },
            None => Response::Error("volume information is unavailable".into()),
        },
        Request::Stat { path } => {
            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            match metadata_of(&full_path, display_name(&full_path)).await {
                Ok(meta) => Response::Metadata(meta),
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::ListDir { path } => {
            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            match tokio::fs::read_dir(&full_path).await {
                Ok(mut entries) => {
                    let mut list = Vec::new();
                    while let Ok(Some(entry)) = entries.next_entry().await {
                        if let Ok(meta) = entry.metadata().await {
                            list.push(FileMetadata {
                                name: entry.file_name().to_string_lossy().to_string(),
                                size: meta.len(),
                                is_dir: meta.is_dir(),
                                created: meta.created().ok().map(Into::into),
                                modified: meta.modified().ok().map(Into::into),
                                permissions: 0,
                            });
                        }
                    }
                    list.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()));
                    Response::DirEntries(list)
                }
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::ReadFile {
            path,
            offset,
            length,
        } => {
            use tokio::io::{AsyncReadExt, AsyncSeekExt};

            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            // One QUIC stream per request; keep a sane upper bound.
            let length = length.min(16 * 1024 * 1024);
            match tokio::fs::File::open(&full_path).await {
                Ok(mut file) => {
                    if let Err(e) = file.seek(std::io::SeekFrom::Start(offset)).await {
                        return Response::Error(e.to_string());
                    }
                    let mut buf = vec![0u8; length as usize];
                    match file.read(&mut buf).await {
                        Ok(read) => {
                            buf.truncate(read);
                            Response::FileData(buf)
                        }
                        Err(e) => Response::Error(e.to_string()),
                    }
                }
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::WriteFile { path, offset, data } => {
            use tokio::io::{AsyncSeekExt, AsyncWriteExt};

            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            if let Some(parent) = full_path.parent() {
                if let Err(e) = tokio::fs::create_dir_all(parent).await {
                    return Response::Error(e.to_string());
                }
            }
            let result = async {
                let mut file = tokio::fs::OpenOptions::new()
                    .create(true)
                    .write(true)
                    .open(&full_path)
                    .await?;
                file.seek(std::io::SeekFrom::Start(offset)).await?;
                file.write_all(&data).await?;
                file.flush().await
            }
            .await;
            match result {
                Ok(()) => Response::Ok,
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::SetFileSize { path, size } => {
            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            let result = async {
                let file = tokio::fs::OpenOptions::new()
                    .write(true)
                    .open(&full_path)
                    .await?;
                file.set_len(size).await
            }
            .await;
            match result {
                Ok(()) => Response::Ok,
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::CreateDir { path } => {
            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            match tokio::fs::create_dir_all(&full_path).await {
                Ok(()) => Response::Ok,
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::Delete { path } => {
            let Some(full_path) = resolve(root, &path) else {
                return Response::Error("Invalid path".to_string());
            };
            if full_path == root {
                return Response::Error("Refusing to delete the share root".to_string());
            }
            let result = match tokio::fs::metadata(&full_path).await {
                Ok(meta) if meta.is_dir() => tokio::fs::remove_dir_all(&full_path).await,
                Ok(_) => tokio::fs::remove_file(&full_path).await,
                Err(e) => Err(e),
            };
            match result {
                Ok(()) => Response::Ok,
                Err(e) => Response::Error(e.to_string()),
            }
        }
        Request::Rename { old_path, new_path } => {
            let (Some(old_full), Some(new_full)) =
                (resolve(root, &old_path), resolve(root, &new_path))
            else {
                return Response::Error("Invalid path".to_string());
            };
            if let Some(parent) = new_full.parent() {
                if let Err(e) = tokio::fs::create_dir_all(parent).await {
                    return Response::Error(e.to_string());
                }
            }
            // Windows refuses to rename onto an existing entry.
            if let Ok(meta) = tokio::fs::metadata(&new_full).await {
                let _ = if meta.is_dir() {
                    tokio::fs::remove_dir_all(&new_full).await
                } else {
                    tokio::fs::remove_file(&new_full).await
                };
            }
            match tokio::fs::rename(&old_full, &new_full).await {
                Ok(()) => Response::Ok,
                Err(e) => Response::Error(e.to_string()),
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn trusted_clients_survive_restart() {
        let root = std::env::temp_dir().join(format!(
            "nearmount-trusted-test-{}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&root);
        let path = root.join("trusted-clients");
        let trusted = TrustedClients::new(path.clone());
        assert!(!trusted.contains("remembered-client"));
        trusted.add("remembered-client", "Office PC");
        assert!(trusted.contains("remembered-client"));
        assert_eq!(trusted.name("remembered-client").as_deref(), Some("Office PC"));

        // Legacy ID-only entries remain trusted and gain the name sent on connect.
        std::fs::write(&path, "legacy-client\n").unwrap();
        let legacy = TrustedClients::new(path.clone());
        assert!(legacy.contains("legacy-client"));
        assert_eq!(legacy.name("legacy-client").as_deref(), Some(""));
        legacy.update_name("legacy-client", "Legacy PC");
        assert_eq!(legacy.name("legacy-client").as_deref(), Some("Legacy PC"));

        // A fresh server instance (one-sided phone history) still trusts it.
        let reloaded = TrustedClients::new(path.clone());
        assert!(reloaded.contains("legacy-client"));
        assert_eq!(reloaded.name("legacy-client").as_deref(), Some("Legacy PC"));

        trusted.remove("remembered-client");
        assert!(!trusted.contains("remembered-client"));
        let after_removal = TrustedClients::new(path.clone());
        assert!(!after_removal.contains("remembered-client"));
        let _ = std::fs::remove_dir_all(&root);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 2)]
    async fn stopping_server_closes_clients_with_sharing_stopped_reason() {
        let port = {
            let probe = std::net::UdpSocket::bind("127.0.0.1:0").expect("probe socket");
            probe.local_addr().expect("probe addr").port()
        };
        let root = std::env::temp_dir().join(format!(
            "nearmount-stop-test-{}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(&root).expect("temp root");

        let config = ServerConfig {
            storage_path: root.clone(),
            state_path: root.clone(),
            device_name: "stop-test".into(),
            port,
            denied_prefixes: Vec::new(),
            approval: None,
            trusted: Arc::new(TrustedClients::new(root.join("trusted-clients"))),
            files: Arc::new(PlainFiles),
        };
        let control = ServerControl::default();
        let task = tokio::spawn({
            let control = control.clone();
            async move { start_server(config, control).await }
        });

        let transport = dc_transport::Transport::new_client(
            "127.0.0.1:0".parse().expect("bind addr"),
            None,
        )
        .expect("client transport");
        let addr = std::net::SocketAddr::from(([127, 0, 0, 1], port));
        let connection = tokio::time::timeout(Duration::from_secs(5), async {
            loop {
                match tokio::time::timeout(
                    Duration::from_millis(500),
                    transport.connect(addr, "stop-test"),
                )
                .await
                {
                    Ok(Ok(connection)) => break connection,
                    Ok(Err(_)) | Err(_) => {}
                }
                tokio::time::sleep(Duration::from_millis(25)).await;
            }
        })
        .await
        .expect("server did not accept a connection in time");

        let mut tracked = false;
        for _ in 0..80 {
            if control
                .connections
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner())
                .len()
                > 0
            {
                tracked = true;
                break;
            }
            tokio::time::sleep(Duration::from_millis(25)).await;
        }
        assert!(tracked, "server did not track the accepted connection");

        control.stop();
        let error = tokio::time::timeout(Duration::from_secs(2), connection.closed())
            .await
            .expect("connection should close promptly");
        assert!(
            dc_transport::is_sharing_stopped(&error),
            "unexpected close reason: {error:?}"
        );

        let result = tokio::time::timeout(Duration::from_secs(3), task)
            .await
            .expect("server task should finish")
            .expect("server task panicked");
        assert!(result.is_ok(), "server returned an error: {result:?}");
        let _ = std::fs::remove_dir_all(&root);
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 2)]
    async fn secure_mode_unwraps_long_key_and_encrypts_later_messages() {
        let port = {
            let probe = std::net::UdpSocket::bind("127.0.0.1:0").expect("probe socket");
            probe.local_addr().expect("probe addr").port()
        };
        let root = std::env::temp_dir().join(format!(
            "nearmount-secure-test-{}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(&root).expect("temp root");

        let approval: Approval = Arc::new(|request| {
            assert!(request.verification_code.is_empty());
            assert_eq!(
                request.code_hash.as_deref(),
                Some(dc_transport::pairing_code_hash("ABCD-EFGH").as_str())
            );
            ApprovalDecision::AllowWithCode {
                code: "ABCDEFGH".into(),
                trust: false,
            }
        });
        let config = ServerConfig {
            storage_path: root.clone(),
            state_path: root.clone(),
            device_name: "secure-test".into(),
            port,
            denied_prefixes: Vec::new(),
            approval: Some(approval),
            trusted: Arc::new(TrustedClients::new(root.join("trusted-clients"))),
            files: Arc::new(PlainFiles),
        };
        let control = ServerControl::default();
        let task = tokio::spawn({
            let control = control.clone();
            async move { start_server(config, control).await }
        });

        let transport = dc_transport::Transport::new_client(
            "127.0.0.1:0".parse().expect("bind addr"),
            None,
        )
        .expect("client transport");
        let addr = std::net::SocketAddr::from(([127, 0, 0, 1], port));
        let connection = tokio::time::timeout(Duration::from_secs(5), async {
            loop {
                match tokio::time::timeout(
                    Duration::from_millis(500),
                    transport.connect(addr, "secure-test"),
                )
                .await
                {
                    Ok(Ok(connection)) => break connection,
                    Ok(Err(_)) | Err(_) => {}
                }
                tokio::time::sleep(Duration::from_millis(25)).await;
            }
        })
        .await
        .expect("server did not accept a connection in time");

        let long_key = dc_transport::generate_long_key();
        let wrapped_key = dc_transport::wrap_secure_key(&connection, "ABCD-EFGH", &long_key)
            .expect("wrap long key");
        let access = Message {
            id: Default::default(),
            payload: Payload::Request(Request::Access {
                client_id: "secure-test-client".into(),
                client_name: "Secure PC".into(),
                auto_connect: false,
                secure: Some(dc_protocol::SecureAccess {
                    code_hash: dc_transport::pairing_code_hash("ABCD-EFGH"),
                    wrapped_key,
                }),
            }),
        };
        let (mut send, mut recv) = connection.open_bi().await.expect("access stream");
        dc_transport::send_message(&mut send, &access, None)
            .await
            .expect("send access");
        let response = dc_transport::recv_message(&mut recv, None)
            .await
            .expect("access decision");
        match response.payload {
            Payload::Response(Response::AccessDecision { granted: true }) => {}
            other => panic!("secure access was not granted: {other:?}"),
        }

        tokio::time::sleep(Duration::from_millis(50)).await;
        let channel = dc_transport::SecureChannel::from_key(&long_key).expect("long channel");
        let list = Message {
            id: Default::default(),
            payload: Payload::Request(Request::ListDir { path: "/".into() }),
        };
        let (mut send, mut recv) = connection.open_bi().await.expect("list stream");
        dc_transport::send_message(&mut send, &list, Some(&channel))
            .await
            .expect("send encrypted list");
        let response = dc_transport::recv_message(&mut recv, Some(&channel))
            .await
            .expect("encrypted list response");
        match response.payload {
            Payload::Response(Response::DirEntries(_)) => {}
            other => panic!("unexpected encrypted response: {other:?}"),
        }

        control.stop();
        let result = tokio::time::timeout(Duration::from_secs(3), task)
            .await
            .expect("server task should finish")
            .expect("server task panicked");
        assert!(result.is_ok(), "server returned an error: {result:?}");
        let _ = std::fs::remove_dir_all(&root);
    }
}





