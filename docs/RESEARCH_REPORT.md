# JioEnhance Mobile — Phase 0 Mandatory Research & Technical Compatibility Report

**Generated:** 2026-12-07  
**Target Repository:** `Nazatric/Jio-Libre`  
**Primary Target Device:** Reliance Jio IPSTB `JMSD200A` (12V DC, Amlogic S905X2, Android 11 API 30 / JioOS)  
**Secondary Target Devices:** `JMSB200A`, `JMSC200A`, `JHSD200`, `JHSC200`

---

## 1. Repository & Source-File Inventory

All five mandatory upstream repositories were cloned and inspected at the source-code, binary-manifest, and X.509 certificate levels before writing any application code:

| Repository | License | Inspected Files & Artifacts |
| :--- | :--- | :--- |
| **`Adityaraj3136/stb-enhance`** | Copyright (c) 2026 Noncoder Tech (Aditya Raj) — All Rights Reserved (Personal/Educational use; no unauthorized redistribution) | `README.md`, `LICENSE`, `index.html`, `voice_assistant_showcase.html`, `.gitattributes`, `1_CLICK_FULL_SETUP.sh/.bat/.ps1`, `APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh/.bat`, `INSTALL_VOICE_AND_REMOTE_MAPPER.sh/.bat`, `UNLOCK_ADB.sh/.bat`, `adb_unlock/unlock_adb.sh/.bat/.ps1`, `adb_unlock/cwmp_acs.py`, `adb_unlock/pass_front.py`, `adb_unlock/fake_dns.py`, `adb_unlock/acs_chain.pem`, `input_helper.dex`, `monet_backup.ab`, `apks/*` (16 APKs) |
| **`vio137/0TV`** | GPL-3.0 / MIT (`upstream/tv-detox`, `launcher-fork`) | `gradle/libs.versions.toml`, `settings.gradle.kts`, `app/build.gradle.kts`, `adb/src/main/kotlin/dev/tidytv/adb/{KadbTvShell.kt,TvConnector.kt,SubnetScanner.kt}`, `core/src/main/kotlin/dev/tidytv/core/ops/{Backup.kt,Debloater.kt,Restorer.kt,ScreenCapture.kt,Remote.kt,TextInput.kt,PrivateDns.kt,LauncherHandover.kt,Commands.kt,TvFacts.kt}`, `core/src/main/kotlin/dev/tidytv/core/lists/Protected.kt`, `app/src/main/java/dev/tidytv/app/net/Discovery.kt` |
| **`flyfishxu/Kadb`** | Apache-2.0 | `kadb/build.gradle.kts`, `kadb-mdns/build.gradle.kts`, `gradle/libs.versions.toml`, `Kadb.kt`, `KadbOptions.kt`, `Kadb.android.kt`, `cert/{KadbCert.kt,OkioFilePrivateKeyStore.kt,KadbCertPolicy.kt}`, `shell/AdbShellResponse.kt`, `exception/AdbAuthException.kt`, `mdns/{KadbMdns.kt,KadbMdnsAndroid.kt,MdnsConfig.kt,MdnsEndpoint.kt,MdnsServiceType.kt,MdnsDiscoveryState.kt}` |
| **`krishnasen2401/jiostb`** | MIT | `README.md`, `FIRMWARE_CATALOG.md`, `DEBLOAT_GUIDE.md`, `post_adb_setup.py`, `mock_acs.py`, `mock_acs_universal.py`, `acs_chain.pem`, `forged_chain.pem`, `rilrootca.pem`, `apks/*` (14 APKs including `mediashell.apk`, `shevery-release.apk`, `monet-launcher.apk`) |
| **`eadxmz/FerroSTB`** | MIT / Apache-2.0 (`LICENSE`, `NOTICE`) | `CONTEXT.md`, `README.md`, `Cargo.toml`, `src/{provisioner.rs,cwmp.rs,dns.rs,ntp.rs,captive.rs,adb.rs,store.rs}`, `tls/{acs_chain.pem,forged_chain.pem}`, `vendor/*` |

---

## 2. Git LFS Investigation Report

- **`.gitattributes` in `Adityaraj3136/stb-enhance`:** Contains only:
  ```gitattributes
  *.sh text eol=lf
  *.bat text eol=crlf
  ```
- **Binary Storage Finding:** None of the APKs or binary assets in `Adityaraj3136/stb-enhance` currently use Git LFS; they are stored as regular Git blobs (`PK\x03\x04` ZIP/APK headers, `dex\n038\x00` DEX header, `ANDROID BACKUP\n5` AB header).
- **LFS / Corrupt-Download Guard Requirement:** Even though upstream currently stores regular Git blobs, GitHub repositories or mirrors can transition to Git LFS or return HTML rate-limit pages or truncated streams. Therefore `StbAssetRepository` implements strict multi-layer binary validation:
  1. **Git LFS Pointer Rejection:** Any file starting with `version https://git-lfs.github.com/spec/v1` or `< 1024` bytes for an APK is immediately rejected; if a Git LFS pointer is encountered on `raw.githubusercontent.com`, the downloader resolves `media.githubusercontent.com/media/...` as fallback and re-validates.
  2. **Magic Header & Archive Integrity:** APKs must start with `PK\x03\x04`, parse cleanly via `java.util.zip.ZipFile`, contain a non-empty `AndroidManifest.xml` and `classes.dex` (or split entries), and pass `APK Sig Block 42` (v2/v3) or `META-INF/*.RSA|*.DSA|*.EC` (v1) signature verification (plus `PackageManager.getPackageArchiveInfo` on Android).
  3. **DEX / AB Validation:** `input_helper.dex` must start with `dex\n` (`64 65 78 0a`) and match known size/SHA-256 when fetched from the pinned upstream version; `monet_backup.ab` must start with `ANDROID BACKUP\n`.
  4. **Resumable HTTP Range + SHA-256 Pinning:** Downloads write to `.part` files using `Range: bytes=<offset>-`, support cancellation, live byte progress, and verify SHA-256 digests before atomic rename.

---

## 3. Exact APK & Binary Asset Inventory (Inspected via Binary AXML Manifest Parser)

### 3.1 `Adityaraj3136/stb-enhance` Binary Assets

| Filename | Present Upstream? | Package Name | Version (`vName` / `vCode`) | SDK (`min` / `target`) | Native ABIs | Size (Bytes) | SHA-256 | Signature |
| :--- | :---: | :--- | :--- | :---: | :--- | ---: | :--- | :--- |
| `input_helper.dex` | Yes (root) | *(DEX helper for `/data/local/tmp/input_helper.dex`)* | DEX `038` | API 26+ | Dalvik bytecode | `5,204` | `10e44ad452864d85bb2ea60b2870e91afc405744d24b4a6d2f3283290c00e43c` | N/A |
| `monet_backup.ab` | Yes (root) | `com.klevico.monet` Android Backup | v5 AB | API 26+ | N/A | `4,067` | `23e17ccdaea6db75196eac57687b2eea75e45750c5e92b85205dd2a693efe982` | N/A |
| `MonetLauncher.apk` | Yes (`apks/`) | `com.klevico.monet` | `1.1.0` (`134`) | 26 / 35 | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | `18,836,494` | `afc34a7002fd8a2e79078b84fbe8b3c73b9f19753cdded27b2401c9ea8819214` | APK Sig v2 |
| `SmartRemoteService.apk` | Yes (`apks/`) | `com.stb.smartremote` | `2.69` (`60`) | 26 / 30 | `armeabi-v7a` (`libvosk.so`, `libjnidispatch.so`) | `42,551,184` | `ff84f11af3161a4ab491e1055a1e0d22e57ada01f4814be6ec49bde8b8173df0` | v1 + v2 |
| `jio_sso_base.apk` | Yes (`apks/`) | `com.media.jio.sso.stb` | `6.1.16` (`6116`) | 26 / 30 | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | `16,914,499` | `c109e457d479c89fd1914c6ed484c383dd08f3bfc270efa127269fdb1f4d89fa` | v1 + v2 |
| `voiceassist_base.apk` | Yes (`apks/`) | `com.android.app.jio.voiceassist` | `4.2.0.1` (`482`) | **29** / 34 | Universal / Java+Compose | `46,701,593` | `448c98f097904e2fc3929b4fb2bc371f8dc837b995772d9b00b79f7920f340e7` | APK Sig v2 |
| `GoogleCast_v1.68.410410_armeabi-v7a.apk` | **MISSING in `apks/`** (referenced in script `if [ -f ... ]`) | `com.google.android.apps.mediashell` | *(Missing in `stb-enhance`; `jiostb/apks/mediashell.apk` has `3.72.446070` (`47,275,016` B, `armeabi-v7a`))* | 28 / 34 | `armeabi-v7a` | N/A in `stb-enhance` | *(Optional user import or stock `pm enable`)* | APK Sig v2 |
| `CastDiscoverySwitch.apk` | Yes (`apks/`) | `com.stb.casttoggle` | `1.8` (`9`) | 24 / 30 | Java/DEX | `129,325` | `7fa78666858d6eb96155c97226dde33063e52d11cc2d12eaa728ecc53ba9da3a` | v1 + v2 |
| `AdGuardDNS.apk` | Yes (`apks/`) | `com.adguard.dnstoggle` | `2.2` (`5`) | 28 / 30 | Java/DEX | `95,737` | `dc4e9532c07628b35dc883cf38d9f5d2e232bf074b3b8408bae904c82205e029` | v1 + v2 |
| `smarttube.apk` | Yes (`apks/`) | `org.smarttube.stable` | `32.80` (`2470`) | 17 / 34 | `armeabi-v7a` | `25,569,109` | `f90eea37b474f848ba37e8bfc37df5ab31517aa41e12d0d38e185e62378488b8` | v1 + v2 |
| `JTV-v2.0-beta.34.apk` | Yes (`apks/`) | `com.fenyx.jtv` | `2.0-beta.34` (`234`) | 24 / 36 | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | `3,583,315` | `39ac7997ac79b5fc4e5b2e93c049a9302b2cee0600656cccbecac8a683f9de9c` | APK Sig v2 |
| `castle.apk` | Yes (`apks/`) | `com.gxnet.castle.indiatv` | `1.1.6` (`38`) | 21 / 36 | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | `15,236,949` | `ec212a549ead5d5c2071febec9b02bfb605c42e2be3d3efa46d6a9a2455e1fa4` | v1 + v2 |
| `Shizuku.apk` | Yes (`apks/`) | `moe.shizuku.privileged.api` | `13.6.0.r1086.2650830c` (`1086`) | 24 / 36 | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | `2,571,773` | `6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f` | APK Sig v2 |
| `AuroraStore.apk` | Yes (`apks/`) | `com.aurora.store` | `4.8.4` (`76`) | 23 / 37 | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | `9,360,088` | `fd9c75d90d0f4a7c132b9b4a5a2cf1992a45e03b8d8ff988b7dcfbc0db2c4d11` | v1 + v2 |
| `AnExplorer.apk` | Yes (`apks/`) | `dev.dworks.apps.anexplorer.pro` | `3.9` (`64`) | 17 / 28 | Multi-ABI | `2,751,345` | `3b16bb964b4e177132ac6ec68d2c85ec7a9a335da641ecf83e71e6d4072e8bba` | v1 (`AEC02B2C.RSA`) |
| `MyJio.apk` | Yes (`apks/`) | `com.jio.myjiotv` | `6.0.38` (`207`) | 23 / 30 | Universal | `12,361,332` | `39be4497af5de11a556162e26c3f72ddd1ff641a1f18fdfa05744f28ad627c24` | v1 + v2 |
| `JioTVPlus.apk` | Yes (`apks/`) | `com.jio.media.jiotvplus` | `2.6.7` (`321`) | 21 / 35 | Multi-ABI | `35,451,887` | `ba275f6fc519e9de83cec56d24d26088598ab5c58efba5509fed07855a7ac896` | v1 + v2 |
| `JioHotstar.apk` | Yes (`apks/`) | `in.startv.hotstar` | `26.10.26.1` (`4727`) | 21 / 36 | Multi-ABI | `62,078,136` | `fa719b38078ab81df5ce075b5590211d9814702de56bd7b57cba78f95ed78202` | v1 + v2 |
| `JioSaavn.apk` | Yes (`apks/`) | `com.jio.media.jiobeats` | `5.9.1` (`30000049`) | 21 / 33 | Universal | `13,479,645` | `9beac515637b51dc1862c498d09cbb8e8105bd3f2451c504c892493f5809889e` | v1 + v2 |

### 3.2 Verified Manifest Component Names

- **`MonetLauncher.apk` (`com.klevico.monet`):**
  - Home Activity: `com.klevico.monet/.HomeActivity` (`exported=true`)
  - Notification Listener: `com.klevico.monet/com.klevico.monet.LauncherNotificationListenerService` (`exported=true`)
  - Dream Service: `com.klevico.monet/.ui.MonetDreamService`
- **`SmartRemoteService.apk` (`com.stb.smartremote` v2.69):**
  - Foreground Key Service: `com.stb.smartremote/.RemoteKeyService` (`exported=true`)
  - Voice Proxy Service: `com.stb.smartremote/.VoiceProxyService` (`exported=true`)
  - Media Notification Listener: `com.stb.smartremote/.MediaNotificationListener` (`exported=true`)
  - Remote Key Mapper UI: `com.stb.smartremote/.KeyMapperActivity` (`exported=true`)
  - Main Activity: `com.stb.smartremote/.MainActivity` (`exported=true`)
- **`voiceassist_base.apk` (`com.android.app.jio.voiceassist` v4.2.0.1):**
  - Voice Recognition Service: `com.android.app.jio.voiceassist/com.android.app.jio.voiceassist.voice.VoiceService.VoiceServiceWrapper` (`exported=true`)
  - **CRITICAL COMPATIBILITY FINDING:** `minSdkVersion = 29` (Android 10+). On legacy Android 9 (`SDK 28`) firmware (`JHSD200 v1 5.7.1`, `JHSC200 5.7.1`), `voiceassist_base.apk` v4.2.0.1 **will fail installation with `INSTALL_FAILED_OLDER_SDK`**! `StbEnhanceExecutor` checks `ro.build.version.sdk >= 29` before attempting to update `voiceassist_base.apk` and preserves the stock Android 9 voice engine if `sdk < 29`.
- **`CastDiscoverySwitch.apk` (`com.stb.casttoggle` v1.8):**
  - Main Activity: `com.stb.casttoggle/.MainActivity` (`exported=true`)
- **`AdGuardDNS.apk` (`com.adguard.dnstoggle` v2.2):**
  - Main Activity: `com.adguard.dnstoggle/.MainActivity` (`exported=true`)

---

## 4. Licensing & Redistribution Report

- **`Adityaraj3136/stb-enhance` LICENSE:** Explicitly states **"All Rights Reserved — No Redistribution: You may not re-upload, host, or distribute these scripts, setup files, or web assets on third-party websites, public repositories, cloud storage links, or messaging channels without prior written permission from the author."**
- **Compliance Design:**
  1. **Zero Unauthorized Bundling:** We do **NOT** commit or redistribute third-party copyrighted APKs or `stb-enhance` proprietary binaries inside this public Git repository.
  2. **On-Demand User Fetch & Official Sources:** `StbAssetRepository` downloads assets directly on the user's own device on demand (into `context.filesDir/stb_apks/` and `context.filesDir/stb_bins/`) from official open-source release URLs (e.g., RikkaApps/Shizuku, yuliskov/SmartTube, AuroraOSS/AuroraStore) or user-configured upstream `stb-enhance` / local SAF APK import, with full attribution to Noncoder Tech (`Adityaraj3136/stb-enhance`), `vio137/0TV`, `flyfishxu/Kadb`, `krishnasen2401/jiostb`, and `eadxmz/FerroSTB`.
  3. **CI/CD Asset Step:** In `.github/workflows/build-apk.yml`, small helper assets can be verified in the ephemeral runner workspace during build validation without committing proprietary third-party APKs or private keys to Git.
  4. **Public Certificates Only:** `rilrootca.pem` (public CA certificate, `CN=RILROOTCA`) contains **only** a public certificate (`-----BEGIN CERTIFICATE-----`) and zero private keys. We **never** commit private keys (`PRIVATE KEY`, `RSA PRIVATE KEY`, `EC PRIVATE KEY`) to GitHub or bundle forged Jio ACS private keys in the APK.

---

## 5. Device & Firmware Compatibility Matrix

| Model | OEM / Board | SoC & Architecture | OS / Firmware | Default Stock Launcher(s) | Provisioning / ADB Persistence Characteristics |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`JMSD200A`** *(Primary)* | SDMC (AirFiber / MSTB Seamless A/B) | Amlogic S905X2 (Quad Cortex-A53, 32-bit `armeabi-v7a` userspace, 2GB RAM, 12V DC) | Android 11 (API 30), JioOS / Build `25.1.9` (`21.1.14`–`25.1.9`) | `com.jio.media.stblauncher`, `com.jio.jiolauncher`, or `com.iwedia.ui.rjio.launcher.reliance` | Pins `CN=RILROOTCA` in TR-069 client; connects on `:8443`/`:9443`. Once ADB `:5555` is authorized, `adb_keys` persists across reboots if `com.jio.tr069client` is **not** removed. |
| **`JMSB200A`** | Bluebank (MSTB) | Amlogic S905X2 (`armeabi-v7a` 32-bit OS) | Android 9 (API 28) / Android 11 (API 30), Build `v2.36` / `23.1.11` | `com.jio.media.stblauncher` / `com.iwedia.ui.rjio.launcher.reliance` | Same MSTB family (`RILROOTCA` trust anchor). On Android 9 builds (`SDK 28`), `voiceassist_base.apk` v4.2.0.1 (`minSdk 29`) must be skipped in favor of stock VoiceAssist. |
| **`JMSC200A`** | Skyworth (MSTB / Hotel `11.2.70-H`) | Amlogic S905X2 (`armeabi-v7a` 32-bit OS) | Android 11 (API 30) | `com.jio.media.stblauncher` / `com.jio.stb.hotellauncher` | MSTB family (`RILROOTCA`). Hotel firmware variants additionally include `com.jio.stb.hotellauncher`. |
| **`JHSD200`** (v1 / v2 / v5) | Droidlogic / Bluebank (`franklin`) | Amlogic S905X2 (`armeabi-v7a` 32-bit OS) | v1: Android 9 (`5.7.1`)<br>v2/v5: Android 11 (`11.0.20` – `11.3.46`, **`11.4.5` patched**) | `com.iwedia.ui.rjio.launcher.reliance` | `11.0.20`–`11.3.46` trust public CAs (eMudhra/Comodo). **Firmware `11.4.5+` (Nov 2026)** sets `CURLOPT_CAPATH=NULL` and pins `/etc/security/cacerts/470af086.0`, rejecting unauthenticated local certs with TLS Alert 48 (`unknown_ca`). **`com.jio.tr069client` MUST remain enabled** or TCP `:5555` drops after cold reboot! |
| **`JHSC200`** (v1 / v2 / v3) | SDMC / Skyworth (`DV8545-Cn2` / `franklin_sdmc`) | Amlogic S905X2 (`armeabi-v7a` 32-bit OS) | Legacy: Android 9 (`5.7.1`, `10.0.11`)<br>v2/v3: Android 11 (`11.0.20` – `11.3.46`, **`11.4.5` `S002C_45` patched**) | `com.iwedia.ui.rjio.launcher.reliance` | Same `franklin` behavior as `JHSD200`. Firmware `11.4.5` (`S002C_45`) is patched against local MITM certs. `com.jio.tr069client` required for cold-boot ADB persistence. |

---

## 6. Certificate & CWMP Protocol Inspection Report

### 6.1 Upstream PEM Inspection Findings
1. **`jiostb/rilrootca.pem`:** Contains **only** 1 public X.509 root CA certificate (`CN=RILROOTCA`, Serial `487B46A5A01DEF9745414AE88A529CE8`, valid `2009-10-14` to `2036-10-18`, `CA:TRUE`, SHA-256 `0F:46:E3:EF:...`). It contains **no private key** and cannot operate a TLS server on its own.
2. **`stb-enhance/adb_unlock/acs_chain.pem` & `FerroSTB/tls/acs_chain.pem`:** Contains a self-signed leaf certificate (`CN=acs.oss.jio.com, O=Jio ACS (local redirect)`, `CA:TRUE`, SAN `DNS:acs.oss.jio.com`, valid `2026-08-02` to `2036-07-30`), followed by `CN=RILROOTCA`, plus an unencrypted PKCS#8 RSA private key matching Cert #1 (not signed by `RILROOTCA` — `openssl verify` returns `error 18: self-signed certificate`).
3. **`jiostb/forged_chain.pem` & `FerroSTB/tls/forged_chain.pem`:** Contains an EC leaf certificate (`CN=acs.oss.jio.com, O=Jio Platforms Ltd`, `CA:FALSE`, EKU `TLS Web Server Authentication`, valid `2025-05-15` to `2028-12-30`), signed by an intermediate (`CN=EM DV TLS CA - G3B`), plus an EC private key matching Cert #1 (`openssl verify -partial_chain` passes between Cert #1 and Cert #2, though Issuer #2 claims Comodo `AAA Certificate Services`).

### 6.2 Strict Security & Compliance Architecture in `JioEnhance Mobile`
- **Why DNS Alone Cannot Enable ADB on a Stock Locked Jio STB:**
  - On an unrooted Android phone, apps **cannot** bind privileged ports `UDP :53` (DNS), `UDP :123` (NTP), or `TCP :80` (Captive Portal), nor can a simple DNS change satisfy mutual/pinned TLS trust for Reliance Jio's production ACS (`acs.oss.jio.com`), especially on patched `11.4.5+` firmware (`CURLOPT_CAPATH=NULL`).
- **Compliant Local CWMP Diagnostic Server (`Tr069CwmpServer.kt`):**
  - Operates strictly for **user-owned or explicitly authorized lab ACS testing environments** using user-supplied TLS server credentials (PEM certificate chain + matching private key imported by the administrator via SAF or ephemerally generated self-signed lab keypair for synthetic/authorized testing).
  - Never embeds Jio's forged private keys, never auto-redirects `acs.oss.jio.com` in NextDNS, and never claims to unlock stock carrier-locked Jio boxes via unauthorized impersonation.
  - Parses SOAP 1.1/1.2 envelopes (`soapenv`, `SOAP-ENV`, `soap-env`), correlates `cwmp:ID`, handles `Inform` -> `InformResponse`, empty HTTP POST -> `204 No Content` (or authorized read-only diagnostic RPCs), `TransferComplete` -> `TransferCompleteResponse`, and inspects PEM chains via BouncyCastle (`PemKeyStoreLoader.kt`), surfacing exact TLS Alert 48 (`certificate_unknown` / `unknown_ca`) diagnostics.

---

## 7. Official `Kadb` v2.1.5 API Verification Report

Inspected directly from `flyfishxu/Kadb` (`2.1.5`):
- **Maven Coordinates:**
  - `com.flyfishxu:kadb:2.1.5` (Maven Central; transitive dependency `com.github.Flyfish233:spake2-java:1.1.1` requires `maven("https://jitpack.io")`)
  - `com.flyfishxu:kadb-mdns:2.1.5` (Maven Central)
  - Note: `Kadb` 2.1.5 compiles with `jvmToolchain(25)` for desktop JVM targets while Android `minSdk = 23`, `compileSdk = 37`. Thus unit tests loading Kadb on JVM use Java 25 toolchain (`foojay-resolver-convention` + JDK 25 in CI), while Android APK compiles cleanly with `JavaVersion.VERSION_17` bytecode for API 26+.
- **Verified Method Signatures:**
  - Identity persistence:
    ```kotlin
    KadbCert.configure(OkioFilePrivateKeyStore(keyFile.toOkioPath()))
    val snapshot: KadbIdentitySnapshot = KadbCert.ensureReady()
    ```
  - Connection creation:
    ```kotlin
    val kadb: Kadb = Kadb.create(host = stbIp, port = 5555, connectTimeout = 3_000, socketTimeout = 95_000)
    val alive: Boolean = kadb.connectionCheck()
    ```
  - Pairing (Android 11+ Wireless Debugging TLS pairing when supported):
    ```kotlin
    Kadb.pair(host = host, port = pairPort, pairingCode = code, name = "JioEnhance")
    ```
  - Shell execution:
    ```kotlin
    val response: AdbShellResponse = kadb.shell(command) // response.output, response.errorOutput, response.exitCode, response.allOutput
    val rawStream: AdbStream = kadb.open("shell:") // persistent low-latency shell session for virtual D-pad & volume hold-to-ramp
    ```
  - File transfer & APK installation:
    ```kotlin
    kadb.push(src = localFile, remotePath = "/data/local/tmp/input_helper.dex", mode = "777".toInt(8))
    kadb.pull(dst = localScreenshotFile, remotePath = "/data/local/tmp/jioenhance_screen.png")
    kadb.install(file = apkFile, "-r", "-g")
    kadb.installMultiple(apks = splitApks, "-r", "-g")
    kadb.resetConnection()
    kadb.close()
    ```
  - mDNS Discovery (`kadb-mdns`):
    ```kotlin
    val mdns = KadbMdnsAndroid(context, MdnsConfig(serviceTypes = setOf(MdnsServiceType.ADB, MdnsServiceType.TLS_CONNECT, MdnsServiceType.TLS_PAIRING)))
    mdns.start() // exposes mdns.state: StateFlow<MdnsDiscoveryState>
    ```
    Combined with `_googlecast._tcp` NSD discovery and parallel `/24` TCP port `5555` probing (`AdbPortProber`) while holding `WifiManager.MulticastLock`.

---

## 8. Package Safety & Script-to-Kotlin Translation Plan

### 8.1 Critical Safety Improvements Over Raw Upstream Shell Scripts
1. **Protection of `com.jio.tr069client`, `com.media.jio.sso.stb`, and `com.jio.store`:**
   - Raw `stb-enhance` Phase 1 ran `pm uninstall -k --user 0 com.jio.tr069client`. Field research in `krishnasen2401/jiostb` (`DEBLOAT_GUIDE.md`) and `eadxmz/FerroSTB` (`CONTEXT.md`) proves that on `JHSD200` / `JHSC200` / `JHSB200`, **`com.jio.tr069client` is what re-opens ADB TCP port `5555` on cold boot**! Removing it permanently locks the user out of wireless ADB on next power cycle, and also breaks weekly JioFiber OTT entitlement token refreshes.
   - Therefore, `StbEnhanceExecutor` **never** disables or uninstalls `com.jio.tr069client` or core Android OS / Bluetooth remote / TV input / SSO packages (`ProtectedPackages`), and keeps `com.jio.store` optional with a documented "Install & Freeze" helper.
2. **Replacement of Fragile `adb restore *.ab` + Blind `input tap 1440 1032`:**
   - Upstream scripts used host-side `adb restore monet_backup.ab` + `sleep 2 && adb shell input tap 1440 1032` (which assumes 4K/1440p coordinates and legacy `backup:` service deprecated on newer Android).
   - `Kadb` does not expose legacy `adb restore` (and Android displays a full-screen confirmation dialog whose button coordinates vary between 720p, 1080p, and 2160p). Instead, `StbEnhanceExecutor`:
     - Supports `bu restore` via `kadb.open("backup:")` only when explicitly requested and verified, **and** natively configures `com.klevico.monet` as default Home (`cmd role add-role-holder --user 0 android.app.role.HOME com.klevico.monet` + `cmd package set-home-activity --user 0 com.klevico.monet/.HomeActivity`), grants verified permissions, and provides clean first-launch fallback instructions without blind screen coordinate taps.
3. **Opt-In Accessibility Preservation (Phase 4):**
   - Upstream scripts unconditionally deleted `enabled_accessibility_services`. `StbEnhanceExecutor` reads and backs up `accessibility_enabled` and `enabled_accessibility_services` first, explains why disabling accessibility services eliminates Bluetooth remote scancode input-filter lag (enabling smooth volume hold-to-ramp), applies it only when opted in, and supports 1-tap restoration.
4. **Runtime Verification of Every Operation:**
   - Every `settings put`, `pm grant`, `appops set`, `dumpsys deviceidle whitelist`, `pm disable-user`, `pm uninstall -k --user 0`, and `am start-foreground-service` command is followed by a read-back verification (`settings get`, `dumpsys package`, `appops get`, `dumpsys deviceidle whitelist`, `pm list packages`, `dumpsys activity services`) so privileged/unsupported operations on a given firmware are accurately reported as `SKIPPED` or `UNSUPPORTED` rather than falsely reported as `SUCCESS`.

---

## 9. Unsupported / Restricted Operations Report

| Feature / Claim | Technical Reality on Unrooted Android Phone (API 26+) | App Implementation |
| :--- | :--- | :--- |
| Binding UDP `:53` (DNS), UDP `:123` (NTP), TCP `:80` (Captive Portal) on Phone | Unrooted Android prohibits apps from binding ports `< 1024`. | Not attempted; clearly explained in Network & Setup Diagnostics. Local CWMP lab server binds unprivileged ports `8443` and `9443`. |
| Enabling ADB on a stock locked Jio STB via DNS change alone | Impossible via DNS alone; requires provider ACS authorization, and firmware `11.4.5+` pins `/etc/security/cacerts/470af086.0` (`CURLOPT_CAPATH=NULL`). | App never claims DNS alone unlocks ADB; never impersonates `acs.oss.jio.com`; provides guided official/supported setup & compatibility diagnostics. |
| Updating `voiceassist_base.apk` v4.2.0.1 on Android 9 (`SDK 28`) STBs | APK has `minSdkVersion=29`; Android 9 PackageManager rejects it with `INSTALL_FAILED_OLDER_SDK`. | Detected via `ro.build.version.sdk`; skipped cleanly on API 28 while keeping stock Android 9 voice recognition service active. |
| Missing `GoogleCast_v1.68.410410_armeabi-v7a.apk` in `stb-enhance/apks/` | File is referenced conditionally in `1_CLICK_FULL_SETUP.sh` (`if [ -f ... ]`) but is not present in upstream `stb-enhance/apks/`. | Phase 7 enables preinstalled `com.google.android.apps.mediashell` on the STB, installs `CastDiscoverySwitch.apk`, allows optional user SAF APK import if `mediashell` is absent, and verifies actual running service & port `:8008`/`:8009` before reporting Cast operational. |
| Restoring app user-data after `pm uninstall` (without `-k`) | `cmd package install-existing` restores the system APK, not deleted `/data/data/<pkg>` state. | App uses non-destructive `pm disable-user --user 0` by default (and `-k` when uninstall-for-user is explicitly selected) and warns users before any package removal. |

---

## 10. Build, Toolchain & Verification Report (added after the first successful CI run)

The first full build was executed in GitHub Actions (`Build APK` workflow) because the sandbox has
no Android SDK and no access to Maven Central or the Gradle distribution servers. The findings
below were all confirmed against the real repositories and are now enforced by the build.

### 10.1 Toolchain

| Component | Version | Note |
| :--- | :--- | :--- |
| Gradle | 9.6.0 | Wrapper checked in. |
| Android Gradle Plugin | 9.4.1 | `compileSdk = 37` with `minorApiLevel = 1`; the CI installs `platforms;android-37.1` and falls back to `platforms;android-37`. |
| Kotlin | 2.4.21 | |
| KSP | 2.3.14 | `symbol-processing-common-deps` pulls `kotlin-stdlib 2.4.0`, which confirms the Kotlin line. |
| JDK | 21 for the build, **25 for the unit tests** | Robolectric ships its Android runtime jars as JVM 25 class files; running the tests on JDK 21 fails with `UnsupportedClassVersionError` inside Robolectric's class loader. |
| Compose BOM | 2026.11.01 | `2026.11.00` does not exist. |
| Material 3 | 1.5.0 | `LinearWavyProgressIndicator` and `MaterialExpressiveTheme` are stable in this release; `LoadingIndicator` is still experimental. |

### 10.2 Published artifacts that differ from the expected versions

| Dependency | Expected | Published | Resolution |
| :--- | :--- | :--- | :--- |
| `com.flyfishxu:kadb` | 2.1.5 | 2.1.5 | Used as-is. |
| `com.flyfishxu:kadb-mdns` | 2.1.5 | **2.1.4 is the newest published version** | The `kadb-mdns` sources are byte-identical between the 2.1.4 and 2.1.5 tags (only `build.gradle.kts` changed) and the module does not depend on the core artifact, so 2.1.4 is used with `kadb` 2.1.5. |

### 10.3 Verified upstream asset hashes

`scripts/verify_upstream_assets.py` downloads the 18 upstream assets from
`raw.githubusercontent.com/Adityaraj3136/stb-enhance/main` and checks them against the pinned
SHA-256 digests and sizes. The check passes in CI: the upstream repository still stores the
binaries as regular Git blobs, **not** as Git LFS pointers, so the runtime LFS-pointer rejection in
`StbAssetRepository` is a guard against a future mirror change rather than a workaround for the
current upstream.

### 10.4 The real `adb backup` header layout

The upstream `monet_backup.ab` was inspected byte by byte:

```
41 4E 44 52 4F 49 44 20 42 41 43 4B 55 50 0A   "ANDROID BACKUP\n"
35 0A                                          "5\n"        <- version
31 0A                                          "1\n"        <- compressed
6E 6F 6E 65 0A                                "none\n"     <- encryption method
78 9C ...                                      deflate stream
```

The third header line is the **compression** flag and the fourth line is the **encryption method**
(`none`, or `AES-256` with the password on a fifth line). The first implementation of
`AndroidBackupArchive.parseHeader` had these two fields swapped, which reported an unencrypted
archive as encrypted; the parser now follows the layout above and is covered by unit tests that
build archives in exactly this format.

### 10.5 What the CI run proves

The `Build APK` workflow now completes end to end:

* `testDebugUnitTest` — 63 tests, all green.
* `assembleDebug` and `assembleRelease` — both succeed; the release APK is produced unsigned
  unless the repository signing secrets are present.
* `JioEnhance-Mobile-apks` artifact — the debug and the release APK.

**Not yet proven:** the app has not been exercised against a physical `JMSD200A`. The ADB restore
exchange in particular (`AdbBackupRestoreClient`) still needs a device-side validation of the
`restore:` greeting and of the archive framing; the client refuses to report success unless the
server answers with an explicit status line.
