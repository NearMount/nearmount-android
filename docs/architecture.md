# NearMount — Architecture (Android)

> As-built architecture of `NearMount 0.1.1`. The Android app exposes device storage over
> a local network; the Windows client mounts it as a drive. Windows is supported today;
> Linux and macOS support is planned. For build and release steps see [README.md](../README.md).

## 1. System overview

```mermaid
flowchart LR
    subgraph Android["Android device (com.nearmount)"]
        UI["Compose UI<br/>MainActivity + NearMountScreen"]
        Sheet["ApprovalBridge / ApprovalSheet"]
        Svc["ShareService<br/>foreground service + locks"]
        FFI["dc-android-ffi (JNI)"]
        Srv["dc-server-core<br/>QUIC server :4242"]
        Store[("Shared storage<br/>/storage/emulated/0")]
        DiscA["Signed unicast discovery<br/>UDP :4243"]
        UI --> Sheet
        Sheet --> FFI
        Svc --> FFI
        FFI --> Srv
        Srv --> Store
        Srv --> DiscA
    end

    subgraph Windows["Windows PC"]
        WinUI["NearMount.exe<br/>UI + flyout + tray"]
        Worker["worker.rs<br/>discovery + QUIC sessions"]
        Dokan["dc-dokan<br/>Dokan 2 mount"]
        Explorer["Explorer / applications<br/>mapped drive"]
        WinUI --> Worker
        WinUI --> Dokan
        Dokan --> Explorer
        Worker --> Dokan
    end

    DiscA -. NMDS unicast UDP 4243 .-> Worker
    Worker <== QUIC/TLS 1.3 + AES-256-GCM, UDP 4242 ==> Srv
```

## 2. Components

| Component | Location | Responsibility |
|---|---|---|
| Android app | `android/android` | Material 3 Compose UI, approval dialog/notification, `ShareService`, language resources, GitHub Releases updater |
| JNI bridge | `rust/crates/dc-android-ffi` | Start/stop server, approval decisions, connected-client count |
| Server core | `rust/crates/dc-server-core` | QUIC server, access approval, trusted clients, file operations, unicast discovery |
| Protocol | `rust/crates/dc-protocol` | `postcard`-serialized `Message`/`Request`/`Response`, length-prefixed over QUIC streams |
| Transport | `rust/crates/dc-transport` | Quinn/rustls QUIC, TOFU certificate pinning, TLS exporter, AES-256-GCM application channel |
| Identity | `rust/crates/dc-identity` | Persistent Ed25519 keypair; device ID is the hex public key |
| Discovery | `rust/crates/dc-discovery` | Signed unicast UDP browser/responder, `DeviceInfo`, signed goodbye |
| VFS contract | `rust/crates/dc-vfs` | Platform-independent async `Vfs` trait |
| Localization | `com.nearmount.language` | Shared key pool with separate `en` (default) and `tr` resources |

Windows-side components (`ui-winrs`, `dc-client-core`, `dc-dokan`, `dc-discovery`) are described in the [Windows architecture](https://github.com/NearMount/nearmount-windows/blob/main/docs/architecture.md).

## 3. Android application

- **UI**: Jetpack Compose with Material 3 (`Scaffold`, `TopAppBar`, cards, `Switch`, `AlertDialog`).
  Screens cover connection status, storage, connected clients, recent activity, saved devices,
  About and language selection. English is the default interface language; Turkish is optional
  (About → Language, radio-button dialog).
- **Service**: `ShareService` runs as a foreground service (`specialUse`) with runtime locks
  so sharing continues while the screen is off. File-access and battery-optimization permissions
  are managed explicitly in the UI.
- **Approval**: Incoming connection requests surface as a high-priority notification and an
  in-app approval sheet. Quick mode displays a verification code derived on both devices;
  secure mode transfers a one-time code out of band (QR on the host screen in secure mode) and
  only the code hash crosses the wire.
- **Updates**: `Update.kt` queries `https://api.github.com/repos/NearMount/nearmount-android/releases/latest`
  and installs a signed `.apk` through a `FileProvider`, after the user grants package-install permission.

## 4. Protocol and transport

`Message { id: Uuid, payload: Payload }` is serialized with `postcard` and framed with a
4-byte little-endian length prefix per bidirectional QUIC stream. Requests include
`Access`, `ListDir`, `ReadFile`, `WriteFile`, `Stat`, `VolumeInfo`, `SetFileSize`, `CreateDir`,
`Delete` and `Rename`; responses carry `AccessDecision`, `DirEntries`, `FileData`, `Metadata`,
`Volume`, `Ok` or `Error`.

- QUIC/TLS 1.3 via `quinn` and `rustls`; certificate pinning uses the SPKI SHA-256 (TOFU).
- A 32-byte session secret is derived with `export_keying_material` (`nearmount-session-v1`).
- After approval, all messages are encrypted with AES-256-GCM using a fresh 12-byte nonce.
- Secure mode wraps a random 256-bit session key with a key derived from the one-time code
  and the TLS exporter; the code itself is never sent.

## 5. Discovery

No multicast or mDNS advertisement is published. The server listens on UDP 4243 for unicast
`NMDS` probes; only a NearMount server holding its Ed25519 identity returns a signed response
carrying the device id (public key), QUIC port, device name, model and start time. The Windows
client verifies the signature and the probe nonce before accepting a device. It probes local
IPv4 subnet neighbours every 5 seconds, drops a device that stops answering for 20 seconds,
and removes it immediately when sharing stops and the server sends a signed `NMGB` goodbye to
recently probing peers. Discovery runs in-process inside `NearMount.exe`; there is no separate
discovery service or named pipe.

## 6. Security model

- Transport: QUIC/TLS 1.3 with TOFU pinning; a changed pin is rejected.
- Device identity: Ed25519 public key hex; client identity: persistent UUID. Authorization
  requires user approval and the trusted-client records.
- Filesystem boundary: `resolve()` blocks path traversal; denied prefixes and root deletion
  are forbidden. Before approval, only `Access` is accepted.
- Discovery: unicast only; responses and goodbyes are Ed25519-signed and bound to a fresh
  nonce. Unrelated software on the LAN receives no NearMount announcement and cannot
  impersonate a device. Discovery never grants file access.

## 7. Persistence and distribution

- Android stores settings, trusted clients, identity keys and TLS material in app-private storage.
- Release APKs are built by `tools/build-android-release.ps1` with the signing key kept outside
  the repository (`NEARMOUNT_SIGNING_DIR`), published under `public/releases/<version>/android/`
  with `SHA256SUMS.txt`, and distributed via GitHub Releases.
- `tools/check_identity.py` verifies that no legacy identity or package names remain.
