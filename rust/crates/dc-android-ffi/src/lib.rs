use jni::JNIEnv;
use jni::JavaVM;
use jni::objects::{GlobalRef, JClass, JObject, JString, JValue};
use jni::sys::jint;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::mpsc::Sender;
use std::sync::Mutex;
use std::time::Duration;
use tokio::runtime::Runtime;
use tokio::task::JoinHandle;
use tracing::{error, info};
use once_cell::sync::Lazy;
use tracing_subscriber::layer::SubscriberExt;
use tracing_subscriber::util::SubscriberInitExt;

static RUNTIME: Lazy<Runtime> = Lazy::new(|| {
    Runtime::new().expect("Failed to create Tokio runtime")
});

/// Handle of the running QUIC server task, if any.
static SERVER: Lazy<Mutex<Option<JoinHandle<()>>>> = Lazy::new(|| Mutex::new(None));
static SERVER_GENERATION: AtomicU64 = AtomicU64::new(0);
static CONTROL: Lazy<Mutex<Option<dc_server_core::ServerControl>>> = Lazy::new(|| Mutex::new(None));
/// Trusted-client store owned by the active server instance.
static TRUSTED: Lazy<Mutex<Option<std::sync::Arc<dc_server_core::TrustedClients>>>> =
    Lazy::new(|| Mutex::new(None));

/// Only one QUIC endpoint may own UDP 4242; binding twice leaves a stale
/// listener that swallows handshakes.
static RUNNING: AtomicBool = AtomicBool::new(false);

/// Pending access decision; the Kotlin dialog resolves it.
static APPROVAL: Lazy<Mutex<Option<Sender<dc_server_core::ApprovalDecision>>>> =
    Lazy::new(|| Mutex::new(None));

/// File codec backed by Kotlin's AndroidKeyStore AES-GCM SecureStore.
struct AndroidSecureFiles {
    vm: JavaVM,
    class: GlobalRef,
}

impl AndroidSecureFiles {
    fn new(vm: JavaVM, class: GlobalRef) -> Self {
        Self { vm, class }
    }

    fn jni_error(env: &mut JNIEnv, error: jni::errors::Error) -> io::Error {
        let _ = env.exception_clear();
        io::Error::other(error.to_string())
    }

    fn read_text_impl(&self, path: &Path) -> io::Result<String> {
        let path_text = path.to_str().ok_or_else(|| {
            io::Error::new(io::ErrorKind::InvalidInput, "secure path is not UTF-8")
        })?;
        let mut env = self
            .vm
            .attach_current_thread()
            .map_err(|error| io::Error::other(error.to_string()))?;
        let jpath = match env.new_string(path_text) {
            Ok(value) => value,
            Err(error) => return Err(Self::jni_error(&mut env, error)),
        };
        let class = unsafe { JClass::from_raw(self.class.as_obj().as_raw()) };
        let result = match env.call_static_method(
            class,
            "readText",
            "(Ljava/lang/String;)Ljava/lang/String;",
            &[JValue::Object(&jpath)],
        ) {
            Ok(value) => value,
            Err(error) => return Err(Self::jni_error(&mut env, error)),
        };
        let object = match result.l() {
            Ok(value) => value,
            Err(error) => return Err(Self::jni_error(&mut env, error)),
        };
        if object.is_null() {
            return Err(io::Error::new(
                io::ErrorKind::NotFound,
                "secure state file not found",
            ));
        }
        let jstr = unsafe { JString::from_raw(object.as_raw()) };
        match env.get_string(&jstr) {
            Ok(value) => Ok(value.into()),
            Err(error) => Err(Self::jni_error(&mut env, error)),
        }
    }

    fn write_text_impl(&self, path: &Path, text: &str) -> io::Result<()> {
        let path_text = path.to_str().ok_or_else(|| {
            io::Error::new(io::ErrorKind::InvalidInput, "secure path is not UTF-8")
        })?;
        let mut env = self
            .vm
            .attach_current_thread()
            .map_err(|error| io::Error::other(error.to_string()))?;
        let jpath = match env.new_string(path_text) {
            Ok(value) => value,
            Err(error) => return Err(Self::jni_error(&mut env, error)),
        };
        let jtext = match env.new_string(text) {
            Ok(value) => value,
            Err(error) => return Err(Self::jni_error(&mut env, error)),
        };
        let class = unsafe { JClass::from_raw(self.class.as_obj().as_raw()) };
        if let Err(error) = env.call_static_method(
            class,
            "writeText",
            "(Ljava/lang/String;Ljava/lang/String;)V",
            &[JValue::Object(&jpath), JValue::Object(&jtext)],
        ) {
            return Err(Self::jni_error(&mut env, error));
        }
        Ok(())
    }
}

impl dc_server_core::SecureFiles for AndroidSecureFiles {
    fn read_text(&self, path: &Path) -> io::Result<String> {
        self.read_text_impl(path)
    }

    fn write_text(&self, path: &Path, text: &str) -> io::Result<()> {
        self.write_text_impl(path, text)
    }
}

fn android_secure_files(env: &mut JNIEnv) -> Option<Arc<dyn dc_server_core::SecureFiles>> {
    let vm = match env.get_java_vm() {
        Ok(vm) => vm,
        Err(error) => {
            error!("FFI: no JavaVM for secure store: {error}");
            return None;
        }
    };
    let class = match env
        .find_class("com/nearmount/SecureStore")
        .and_then(|class| env.new_global_ref(class))
    {
        Ok(class) => class,
        Err(error) => {
            error!("FFI: secure store unavailable: {error}");
            return None;
        }
    };
    Some(Arc::new(AndroidSecureFiles::new(vm, class)))
}

fn init_logging() {
    static INIT: std::sync::Once = std::sync::Once::new();
    INIT.call_once(|| {
        if let Ok(layer) = tracing_android::layer("NearMountNative") {
            let _ = tracing_subscriber::registry().with(layer).try_init();
        }
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nearmount_NativeCore_startServer(
    mut env: JNIEnv,
    _class: JClass,
    storage_path: JString,
    state_path: JString,
    device_name: JString,
    port: jint,
) {
    init_logging();

    let storage_path: String = match env.get_string(&storage_path) {
        Ok(value) => value.into(),
        Err(e) => {
            error!("FFI: invalid storage path: {e}");
            return;
        }
    };
    let state_path: String = match env.get_string(&state_path) {
        Ok(value) => value.into(),
        Err(e) => {
            error!("FFI: invalid state path: {e}");
            return;
        }
    };
    let device_name: String = match env.get_string(&device_name) {
        Ok(value) => value.into(),
        Err(e) => {
            error!("FFI: invalid device name: {e}");
            return;
        }
    };
    let port = port as u16;

    if RUNNING.swap(true, Ordering::SeqCst) {
        info!("FFI: Server already running, ignoring start request");
        return;
    }

    info!("FFI: Starting server: {device_name} on port {port} sharing {storage_path}");

    let files = match android_secure_files(&mut env) {
        Some(files) => files,
        None => {
            RUNNING.store(false, Ordering::SeqCst);
            return;
        }
    };
    let vm = match env.get_java_vm() {
        Ok(vm) => vm,
        Err(e) => {
            error!("FFI: no JavaVM: {e}");
            RUNNING.store(false, Ordering::SeqCst);
            return;
        }
    };
    let bridge = match env
        .find_class("com/nearmount/ApprovalBridge")
        .and_then(|class| env.new_global_ref(class))
    {
        Ok(bridge) => bridge,
        Err(e) => {
            error!("FFI: approval bridge unavailable: {e}");
            RUNNING.store(false, Ordering::SeqCst);
            return;
        }
    };
    let approval: dc_server_core::Approval = std::sync::Arc::new(move |request| {
        let Ok(mut env) = vm.attach_current_thread() else {
            return dc_server_core::ApprovalDecision::Deny;
        };
        let Ok(name) = env.new_string(&request.client_name) else {
            return dc_server_core::ApprovalDecision::Deny;
        };
        let code = match env.new_string(&request.verification_code) {
            Ok(value) => JObject::from(value),
            Err(_) => JObject::null(),
        };
        let code_hash = match request.code_hash.as_deref() {
            Some(value) => match env.new_string(value) {
                Ok(value) => JObject::from(value),
                Err(_) => JObject::null(),
            },
            None => JObject::null(),
        };
        let (tx, rx) = std::sync::mpsc::channel();
        if let Ok(mut slot) = APPROVAL.lock() {
            *slot = Some(tx);
        }
        let class = unsafe { JClass::from_raw(bridge.as_obj().as_raw()) };
        if env
            .call_static_method(
                class,
                "requestAccess",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                &[
                    JValue::Object(&name),
                    JValue::Object(&code),
                    JValue::Object(&code_hash),
                    JValue::Bool(request.auto_connect as u8),
                ],
            )
            .is_err()
        {
            if let Ok(mut slot) = APPROVAL.lock() {
                slot.take();
            }
            return dc_server_core::ApprovalDecision::Deny;
        }
        match rx.recv_timeout(std::time::Duration::from_secs(180)) {
            Ok(decision) => decision,
            Err(_) => {
                // The request timed out (or the UI was dismissed without a
                // decision); clear the stale Android approval sheet/notification.
                let class = unsafe { JClass::from_raw(bridge.as_obj().as_raw()) };
                let _ = env.call_static_method(class, "clear", "()V", &[]);
                dc_server_core::ApprovalDecision::Deny
            }
        }
    });

    let trusted = std::sync::Arc::new(dc_server_core::TrustedClients::with_store(
        PathBuf::from(&state_path)
            .join(".nearmount")
            .join("trusted-clients"),
        files.clone(),
    ));
    if let Ok(mut slot) = TRUSTED.lock() {
        *slot = Some(trusted.clone());
    }
    let control = dc_server_core::ServerControl::default();
    if let Ok(mut slot) = CONTROL.lock() {
        *slot = Some(control.clone());
    }
    let generation = SERVER_GENERATION.fetch_add(1, Ordering::SeqCst) + 1;
    let handle = RUNTIME.spawn(async move {
        let config = dc_server_core::ServerConfig {
            storage_path: PathBuf::from(storage_path),
            state_path: PathBuf::from(state_path),
            device_name,
            port,
            // Other apps' data/obb stay unreachable even with MANAGE.
            denied_prefixes: vec!["/Android/data".into(), "/Android/obb".into()],
            approval: Some(approval),
            trusted,
            files,
        };
        let result = dc_server_core::start_server(config, control).await;
        if SERVER_GENERATION.load(Ordering::SeqCst) == generation {
            RUNNING.store(false, Ordering::SeqCst);
        }
        match result {
            Ok(()) => info!("FFI: Server stopped"),
            Err(e) => error!("FFI: Server error: {e}"),
        }
    });

    if let Ok(mut server) = SERVER.lock() {
        if let Some(previous) = server.take() {
            previous.abort();
        }
        *server = Some(handle);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nearmount_NativeCore_stopServer(
    _env: JNIEnv,
    _class: JClass,
) {
    RUNNING.store(false, Ordering::SeqCst);
    let control = CONTROL
        .lock()
        .ok()
        .and_then(|mut slot| slot.take());
    if let Some(control) = control {
        // Sends the terminal "sharing stopped" close frame to every client.
        control.stop();
    }
    if let Ok(mut slot) = APPROVAL.lock() {
        if let Some(tx) = slot.take() {
            let _ = tx.send(dc_server_core::ApprovalDecision::Deny);
        }
    }
    let handle = SERVER
        .lock()
        .ok()
        .and_then(|mut slot| slot.take());
    if let Some(handle) = handle {
        RUNTIME.spawn(async move {
            let _ = tokio::time::timeout(Duration::from_secs(3), handle).await;
            info!("FFI: Server shutdown finished");
        });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nearmount_NativeCore_decideAccess(
    mut env: JNIEnv,
    _class: JClass,
    granted: jni::sys::jboolean,
    code: JString,
    trust: jni::sys::jboolean,
) {
    let code = if code.is_null() {
        String::new()
    } else {
        env.get_string(&code)
            .map(|value| value.into())
            .unwrap_or_default()
    };
    let trusted = trust != 0;
    let decision = if granted == 0 {
        dc_server_core::ApprovalDecision::Deny
    } else if code.trim().is_empty() {
        dc_server_core::ApprovalDecision::Allow { trust: trusted }
    } else {
        dc_server_core::ApprovalDecision::AllowWithCode {
            code,
            trust: trusted,
        }
    };
    if let Ok(mut slot) = APPROVAL.lock() {
        if let Some(tx) = slot.take() {
            let _ = tx.send(decision);
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nearmount_NativeCore_clientCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    dc_server_core::active_connections() as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_nearmount_NativeCore_forgetTrustedClient(
    mut env: JNIEnv,
    _class: JClass,
    state_path: JString,
    client_id: JString,
) {
    let Ok(state_path) = env.get_string(&state_path) else {
        return;
    };
    let state_path: String = state_path.into();
    let Ok(client_id) = env.get_string(&client_id) else {
        return;
    };
    let client_id: String = client_id.into();
    let path = PathBuf::from(&state_path)
        .join(".nearmount")
        .join("trusted-clients");
    let active = TRUSTED
        .lock()
        .ok()
        .and_then(|slot| slot.clone())
        .filter(|trusted| trusted.path() == path);
    match active {
        Some(trusted) => trusted.remove(client_id.trim()),
        None => {
            let Some(files) = android_secure_files(&mut env) else {
                return;
            };
            dc_server_core::TrustedClients::with_store(path, files).remove(client_id.trim());
        }
    }
}
