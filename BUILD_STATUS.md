# BlueMez Build & Verification Status

## Implemented & Compiling Components
- **Branding & Launcher Icon**: Custom BlueMez adaptive launcher icon (`#07162D` midnight navy + cyan/electric-blue geometric mesh emblem), bundled `Space Grotesk`, `Plus Jakarta Sans`, and `JetBrains Mono` typography, Light/Dark/System M3 theme.
- **Versioned Binary Protocol (`BMZ v1`)**: Strict frame headers, bounded payloads, CRC32 integrity verification, partial-stream frame reader, and binary codecs for Handshake, Route Request/Response, E2EE Envelope, Hop/E2E/Read ACKs, and File Transfers.
- **End-to-End Cryptography & Trust**: EC P-256 (`secp256r1`) dual identity keys wrapped by Android Keystore AES-256-GCM master key, Ephemeral-Static ECDH + HKDF-SHA256 + AES-256-GCM envelopes, ECDSA signatures, 6-digit SAS verification, visual fingerprint matrix, and key-change warning.
- **Multi-Hop Mesh Router & Store-and-Forward**: Simultaneous direct RFCOMM connection registry, loop-free on-demand route discovery (`ROUTE_REQUEST` / `ROUTE_RESPONSE`), hop/TTL enforcement, persistent Room deduplication, opaque encrypted relay queue, and dual `HOP_ACK` vs `E2E_ACK` delivery semantics.
- **Bluetooth Classic Transport**: Native `BluetoothAdapter` checks, RFCOMM server listener, outgoing client connections with discovery cancellation & timeouts, real bonded/nearby device discovery, and Android 12+ / legacy permission handling.
- **Streaming File Transfer Engine**: Photo Picker & SAF document input, MIME/filename validation, 24 KB chunked AES-256-GCM streaming, SHA-256 verification, resume/cancel/retry, and `FileProvider` viewing.
- **Foreground Service & Notifications**: `connectedDevice` foreground service, notification channels, and bounded friend auto-reconnect.
- **UI Screens**: Home, Discovery, Chats, Chat (Malayalam/English/Unicode, reactions, replies, search, status legend), Mesh Topology Canvas, Transfers, Peer Profile, and Settings.
- **GitHub Release Automation**: `.github/workflows/android-release.yml` with PR test gate, monotonic `versionCode`/`versionName`, secret-based release signing, `apksigner` verification, SHA-256 checksums, and GitHub Release publishing.

## Automated Verification Status
- **Unit Tests**: Protocol framing, partial reads, invalid frame rejection, ECDH/HKDF/AES-GCM encryption, tamper/relay opacity rejection, SAS codes, routing table, and file validation.
- **JVM Multi-Hop Integration Tests**: Robolectric + Room in-memory + piped stream test verifying 3-node (`A <-> B <-> C`) indirect discovery, E2EE Malayalam delivery, relay opacity, `E2E_ACK`, and disconnect/reconnect store-and-forward recovery.
- **Release APK Build**: Verified locally via Gradle build.

## Unverified / Requires Physical Hardware & GitHub Runner
- **Two-Device & Three-Device Physical Bluetooth Classic Tests**: Cannot be executed inside this cloud container (no physical Bluetooth radios or ADB emulators). Must be verified on 2–3 physical Android phones following `README.md`.
- **GitHub Actions Remote Workflow Execution**: `.github/workflows/android-release.yml` requires pushing to GitHub and configuring the four `ANDROID_KEYSTORE_*` repository secrets before a remote GitHub Release run occurs.
