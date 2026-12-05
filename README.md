# BlueMez — Offline Encrypted Multi-Hop Bluetooth Mesh Messenger

BlueMez is a completely offline native Android communication app (`com.aistudio.bluemez.kxmzpq`) that connects Android phones over Bluetooth Classic RFCOMM sockets and routes end-to-end encrypted messages, images, videos, and documents across multiple hops without internet, Wi-Fi, mobile data, or external servers.

---

## 1. How to Build

```bash
# Run unit & Robolectric multi-hop integration tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build signed release APK (with keystore environment variables)
KEYSTORE_PATH=/path/to/release.keystore \
STORE_PASSWORD=your_store_pass \
KEY_PASSWORD=your_key_pass \
./gradlew assembleRelease
```

---

## 2. How to Install on Two Phones

1. Enable **Install from unknown sources** (or install via Android Studio / USB debugging).
2. Install the BlueMez APK on Phone A and Phone B.
3. Open BlueMez on both phones and grant **Nearby Devices** (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`) and **Notifications** permissions.
4. Turn on **Bluetooth** on both phones.

---

## 3. How to Install on Three Phones (A – B – C Mesh)

1. Install BlueMez on Phone A, Phone B, and Phone C.
2. Place Phone B physically between Phone A and Phone C so A can reach B, B can reach C, and A is out of direct Bluetooth range of C.
3. Start the BlueMez Mesh Node on all three devices (**Home → Start Mesh**).

---

## 4. How to Discover Devices

1. On Phone B, tap **Home → Discoverable** (or the eye icon in **Nearby Devices**) to accept Android's system discoverability prompt.
2. On Phone A, tap **Home → Scan Nearby** and press **Scan Devices**.
3. Real Bluetooth Classic devices detected by Android's `BluetoothAdapter` appear under **Discovered Nearby** along with paired devices under **Paired Bluetooth Devices**.

---

## 5. How to Connect Devices

1. Tap **Pair** (if required by your Android OEM) and then **Connect** on Phone B's entry from Phone A.
2. Both phones complete a signed BlueMez cryptographic handshake (`ECDSA P-256`).
3. When prompted, compare the **6-digit SAS code** or visual fingerprint matrix and tap **Approve & Trust**.

---

## 6. How to Create an A–B–C Mesh

1. Connect **Phone A ↔ Phone B**.
2. Connect **Phone B ↔ Phone C** (ensure **Act as Encrypted Relay Node** is enabled on Phone B in **Mesh** or **Settings**).
3. Phone A and Phone B exchange `ROUTE_REQUEST` and `ROUTE_RESPONSE` frames across B.
4. On Phone A's **Mesh** tab, Phone C appears as **Reachable through Relay B — 2 hops**, and Phone A can open a chat directly with Phone C.

---

## 7. How Relay Forwarding Works

- Packets carry a versioned binary header (`BMZ v1`) containing `packetId`, `senderId`, `recipientId`, `previousHopId`, `hopCount`, `ttl`, `expiresAt`, and `CRC32`.
- Intermediate nodes increment `hopCount`, decrement `ttl`, record deduplication IDs in Room, send a `HOP_ACK` to the previous hop, and forward toward `nextHopPeerId`.
- If the next hop is temporarily unavailable, the relay stores the **opaque encrypted packet** in Room's `relay_queue` (bounded by `relayStorageLimitMb` and `expiresAt`) and forwards automatically when connectivity returns.
- Relay availability requires intermediate devices to stay powered on, within Bluetooth range, and running the BlueMez mesh foreground service.

---

## 8. How Encryption Works

- **Identity:** Each device generates dual EC P-256 (`secp256r1`) keypairs (ECDSA signing + static ECDH agreement), protected at rest with an **Android Keystore AES-256-GCM master key**.
- **Per-Message E2EE:** Senders generate an ephemeral EC P-256 keypair, perform **ECDH** with the recipient's agreement public key, derive a 256-bit key via **HKDF-SHA256**, encrypt with **AES-256-GCM** (random 12-byte IV + metadata AAD), and sign with **SHA256withECDSA**.
- **Relay Privacy:** Intermediate relays never possess the recipient's private key or AES key and never store plaintext messages.
- **Acknowledgements:** **Forwarded** (`HOP_ACK`) means the next relay accepted the packet; **Delivered** (`E2E_ACK`) is shown only after the final recipient decrypts, verifies, and stores the message.

---

## 9. How to Send Images, Videos, and Documents

1. Open any chat and tap the **Gallery icon** (Android Photo Picker for JPEG, PNG, WebP, MP4) or **Clip icon** (Storage Access Framework for PDF/documents).
2. BlueMez streams files in bounded **24 KB encrypted chunks** (`AES-256-GCM` with per-transfer ECDH+HKDF session key) without loading entire videos into RAM.
3. The recipient verifies every chunk and checks the full-file **SHA-256** digest before marking the transfer `COMPLETED` and sending `TRANSFER_ACK`.

---

## 10. How to Test Offline Functionality

1. Enable **Airplane Mode** on all test phones, then re-enable **Bluetooth only** (Wi-Fi and cellular data remain OFF).
2. BlueMez declares **zero `INTERNET` permissions** in `AndroidManifest.xml` and operates entirely over Bluetooth Classic RFCOMM.

---

## 11. Known Platform Limitations

- Android OEMs cap simultaneous Bluetooth Classic RFCOMM piconet connections (typically 3–7 active links depending on the chipset).
- Aggressive OEM battery optimization can suspend background services if battery unrestricted mode is not granted by the user.
- Bluetooth Classic throughput varies with RF interference and multi-hop relay load; large videos take longer across 2+ hops.

---

## 12. Automated Tests & GitHub APK Release Automation

### Running Tests Locally

```bash
./gradlew :app:testDebugUnitTest
```

### Configuring GitHub Repository Secrets for Automatic APK Releases

The workflow at `.github/workflows/android-release.yml` automatically runs unit tests on pull requests and builds, signs, and publishes a versioned APK to **GitHub → Releases** on every push to `main` (or manual `workflow_dispatch`).

1. **Generate an Android upload keystore** (once, keep it backed up safely outside Git):
   ```bash
   keytool -genkeypair -v \
     -keystore bluemez-release.jks \
     -alias upload \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. **Base64-encode the keystore**:
   ```bash
   base64 -w 0 bluemez-release.jks   # Linux
   base64 -i bluemez-release.jks     # macOS
   ```
3. In your GitHub repository, go to **Settings → Secrets and variables → Actions → New repository secret** and add:
   - `ANDROID_KEYSTORE_BASE64`: Base64 string of `bluemez-release.jks`
   - `ANDROID_KEYSTORE_PASSWORD`: Your keystore store password
   - `ANDROID_KEY_ALIAS`: Your key alias (e.g., `upload`)
   - `ANDROID_KEY_PASSWORD`: Your key password
4. Push to `main`. Failed tests or failed release builds will **never** publish a release, pull requests only run validation tests, and every successful `main` push creates a unique tag (`v1.0.1`, `v1.0.2`, ...) with the signed `BlueMez-v*.apk` and SHA-256 checksum attached.
