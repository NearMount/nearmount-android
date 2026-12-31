# NearMount for Android — Privacy Policy

**Effective date:** December 31, 2026

This Privacy Policy explains how the NearMount Android application ("NearMount", "the app", "we") handles information when you use it. NearMount is developed as an open-source project under the MIT License.

## Summary

NearMount is designed to work on your local network without an account, cloud service, advertising, or analytics. When you start sharing, the app makes the storage you choose available to computers you approve on the same local network. The app does not send your files or usage data to the developer.

## Information processed by the app

NearMount does not require an account and does not collect names, email addresses, phone numbers, contacts, location, or telemetry. To provide its features, the app processes the following information locally on your device:

- **Device identity and security keys:** An Ed25519 identity key pair and a TLS private key are generated on your device and used to identify the device and encrypt connections. These are stored in the app's private storage.
- **Trusted devices:** When you approve a computer, the app stores the computer's random client identifier and the computer name you approved so it can be shown in **Saved devices** and used for future connections.
- **Shared storage:** When sharing is active, the app reads the storage you have made available so an approved computer can browse and access it as a mounted drive.
- **App preferences:** Language, device name, update-check preferences, and similar settings are stored locally.
- **Update information:** The app may check GitHub Releases over HTTPS for new versions and download an update package when you choose to update.

## Permissions and their purposes

- **All files access / storage access:** Required only to share device storage with approved computers when you start sharing.
- **Camera:** Used only to scan a pairing QR code. The app does not take or upload photos on its own.
- **Internet, network state, and Wi-Fi state/control:** Used for local-network discovery, encrypted device-to-device connections, keeping an active sharing session reliable, and checking for updates.
- **Notifications and foreground service:** Used to show the ongoing sharing notification required while sharing runs in the background.
- **Battery optimization and wake lock:** Used to keep sharing active when you allow background operation.
- **Boot completed:** Used to restore the sharing service after a device restart when sharing was left enabled.
- **Install unknown apps:** Used only to install an update package you choose to download from NearMount's GitHub Releases.

NearMount does not request location or telephony permissions.

## Local-network communications

NearMount communicates directly with other NearMount apps on your local network. Discovery uses signed unicast probes on UDP port 4243, and file access uses encrypted QUIC/TLS connections on UDP port 4242. The app does not advertise its service over mDNS and does not route traffic through a cloud relay. Computers must be approved before they can access shared storage, and you can remove trusted devices at any time from **Saved devices**.

## Storage and security

Security-sensitive app data—device identity, TLS private key, and the trusted-device list—is stored in the app's private storage and encrypted with an AES-256-GCM key held by Android Keystore. Android backup is disabled for the app (`allowBackup="false"`), so this data is not included in Android cloud backups. Local data is removed when you uninstall the app or clear its storage; removing a trusted device deletes that device from the stored list.

No method of storage or transmission is completely secure. You are responsible for protecting access to your device and for the files you choose to share.

## Sharing and third parties

We do not sell, rent, or share personal information with third parties. The app does not include advertising networks, analytics SDKs, or crash-reporting services.

Files and device information exchanged while sharing are transmitted directly between your Android device and computers you approve. Those computers may store or copy files you access; those copies are outside NearMount's control.

The app uses GitHub Releases to distribute updates. When you check for or download an update, your device contacts GitHub (GitHub, Inc. / Microsoft) over HTTPS and GitHub's privacy statement applies. No account information is sent because NearMount does not have accounts.

## Your choices and deletion

You can stop sharing at any time, revoke Android permissions in system settings, remove trusted computers individually or in bulk from **Saved devices**, or clear all app data by clearing the app's storage or uninstalling it. Disabling or uninstalling NearMount does not delete copies of files that may already exist on connected computers.

## Children's privacy

NearMount is not directed at children and does not knowingly collect personal information from children.

## Changes to this policy

We may update this policy as the app changes. The current version will be published in this repository with a new effective date.

## Contact

For privacy questions or requests, please open an issue in the NearMount Android repository:

https://github.com/NearMount/nearmount-android/issues

NearMount is maintained by Metin Altıkardeş under the NearMount project.
