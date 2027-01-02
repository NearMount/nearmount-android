# <img src="docs/assets/nearmount-icon.png" alt="NearMount icon" width="32" /> NearMount — Android

**Cross-device drive access.** Expose your device's storage as a drive on a computer on the same local network. Windows is supported today; Linux and macOS support is planned.

- **Source repository:** `NearMount/nearmount-android`
- **Windows client:** [NearMount/nearmount-windows](https://github.com/NearMount/nearmount-windows)
- **Releases:** [GitHub Releases](https://github.com/NearMount/nearmount-android/releases)

## Screenshots

<p align="center">
  <img src="docs/screenshots/android.png" alt="NearMount on Android" width="300" />
  <img src="docs/screenshots/in-control-center.png" alt="NearMount in control center" width="300" />
</p>

## Features

- Encrypted local-network connection with verification-code approval
- Quick and secure pairing; in secure mode the QR code is shown on the host computer screen only
- Explicit file-access and battery-optimization permission controls
- Connected client, storage summary and recent activity
- Interface language: **English** (default) and **Turkish** (About → Language)

## Installation

Download the signed `NearMount-<version>.apk` from Releases and install it on your device. Verify integrity with `SHA256SUMS.txt`:

```bash
sha256sum -c SHA256SUMS.txt
```

The app checks this repository's GitHub Releases feed for updates.

## Building from source

Requirements: Android SDK 34, NDK 30, `cargo-ndk`, JDK 17, Gradle 8.7.

The signing key is stored outside the repository and pointed to by `NEARMOUNT_SIGNING_DIR` (`keystore.properties` + `.jks`):

```powershell
$env:NEARMOUNT_SIGNING_DIR = "$env:USERPROFILE\NearMount\signing"
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build-android-release.ps1 -Version 0.1.1
```

Output: `dist/android/NearMount-0.1.1.apk`

## Privacy

See [PRIVACY.md](PRIVACY.md) for how NearMount handles data and permissions.

## License

NearMount is distributed under the MIT License — `Copyright (c) 2027 Metin Altıkardeş`. See [LICENSE](LICENSE).
