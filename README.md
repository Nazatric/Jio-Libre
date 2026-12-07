# JioEnhance Mobile

A native Android companion app for Reliance Jio set-top boxes (STBs). It runs on your phone,
talks to the TV over the local network, and gives you a safe, guided way to unlock, configure and
recover a Jio STB — the same tasks that the community `stb-enhance` scripts perform, but with
verification, rollback and an interactive UI instead of a shell script.

**Primary target:** `JMSD200A` (Amlogic S905X2, Android 11 / API 30, JioOS build `25.1.9`,
Seamless A/B). Secondary targets: `JMSB200A`, `JMSC200A`, `JHSD200`, `JHSC200`.

---

## What it does

The app is organised as four tabs:

| Tab | Purpose |
| :--- | :--- |
| **Home** | The status at a glance: whether the phone can reach the box, which model and firmware it runs, the phone's own LAN address, and any problem that would get in the way (a VPN, mobile data, a subnet mismatch). One obvious next step: open the guide, or go straight to the TV Hub once the upgrade has run. |
| **Guide** | Four short steps that walk you from "nothing works" to "the box talks to this phone": put both devices on the same Wi-Fi, point `acs.oss.jio.com` at the phone with a NextDNS rewrite, give the box a static address, then power-cycle it. Every button performs a real action, and the last one starts the local CWMP server so the phone is already listening when the box boots. |
| **Upgrade** | The ten-phase `stb-enhance` workflow as one button: pick a preset, optionally customise the apps, and press *Back up and upgrade*. A safety backup of your packages and settings is taken first, every phase is verified and reported live, and the run can be stopped at any time. |
| **TV Hub** | A virtual remote (including press-and-hold volume ramping), text entry, APK sideloading from the phone, the voice-command cheat sheet, screenshots, an interactive ADB shell, quick system controls and backup restoration. |

---

## Safety rules the app enforces

These are hard rules in the code, not suggestions:

* **Nothing restricted is bundled.** The upstream `stb-enhance` licence forbids unauthorised
  redistribution, so no upstream APK, `.ab` archive or private key is shipped in the app. Assets
  are fetched on demand from the documented upstream URLs, or imported by you through the Storage
  Access Framework. Every download is verified against a pinned SHA-256 digest, its size, its
  container structure and (for APKs) its signing certificate.
* **The carrier's TR-069 client is only removed where it is safe.** On the `JMSD200A` the client
  is removed for the current user so that wireless ADB stays available; on every other model it is
  only frozen, because there it is what re-opens TCP 5555 after a cold reboot. Core management,
  security, recovery, remote, IME and input packages stay protected.
* **Accessibility optimisation is opt-in and reversible.** The service is enabled only with an
  explicit user action and is restored together with the rest of the safety backup.
* **Monet is only reported as ready after it is installed *and* the Home activity has been
  verified** — not merely after the APK was pushed.
* **The CWMP server only talks to the box you are setting up.** It serves the real TR-069
  exchange, but it never changes a setting on a device that is not on the authorised list, and
  the management request it sends is always one of the two documented provisioning parameters.
* **TLS `certificate_unknown` / alert 48 is explained accurately.** The Jio firmware pins the
  `RILROOTCA` anchor, so a locally generated certificate is refused. The app says exactly that,
  and then falls back to the next identity it has — the upstream ACS chain, then the upstream
  forged chain — instead of silently substituting an unrelated certificate.
* **NextDNS rewrites are limited to one carrier host.** `acs.oss.jio.com` — the set-top box
  provisioning host — is the single carrier name that may be pointed at the phone. Every other
  carrier production domain (`*.jio.com`, `*.ril.com`, `*.reliancejio.com`) is refused outright,
  and the API key is stored encrypted and is never logged.
* **Rollback.** Every phase of the upgrade records what it changed, and the safety backup
  (tracked settings, package state, Home activity, accessibility services, notification listeners
  and private-DNS state) can be restored over ADB.
* **No key material is bundled.** The upstream licence forbids redistribution, so no PEM file is
  shipped inside the APK. The identities are fetched at runtime from the upstream project URL
  into the app's private cache, or supplied by you; they never touch shared storage.

See [`docs/RESEARCH_REPORT.md`](docs/RESEARCH_REPORT.md) for the full compatibility, signing,
licensing, firmware and CWMP/TLS findings that the implementation is based on.

---

## Building

The project builds with **Gradle 9.6 / AGP 9.4.1 / Kotlin 2.4.21** and needs **JDK 21**. The
unit tests additionally need a **JDK 25** toolchain, because Robolectric ships its Android runtime
jars as JVM 25 class files.

```bash
./gradlew testDebugUnitTest      # unit tests
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # release APK (unsigned unless a keystore is configured)
```

Signing is optional. Provide the keystore either as environment variables
(`ANDROID_KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) or as
`keys/signing.properties`; without them the release build produces an **unsigned** APK rather than
a fake public key.

### Continuous integration

`.github/workflows/build-apk.yml` runs on every push and pull request and:

1. installs the compile SDK (`platforms;android-37.1`, falling back to `platforms;android-37`),
2. validates the pinned hashes of the 18 upstream assets,
3. checks that every Compose icon usage has a matching import,
4. runs the unit tests and reports every failure as an annotation,
5. builds the debug and release APKs,
6. uploads both APKs, the test report and the build log as artifacts,
7. signs the release APK when the repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
   `KEY_ALIAS` and `KEY_PASSWORD` are configured.

`scripts/verify_upstream_assets.py` downloads the upstream assets and checks them against the
pinned SHA-256 digests and sizes; `scripts/emit_gradle_annotations.py` and
`scripts/emit_test_report_annotations.py` turn a Gradle log and the JUnit XML reports into GitHub
annotations so a failure can be diagnosed without downloading the log.

---

## Project layout

```
app/src/main/java/com/jioenhance/mobile/
├── data/          Room database, DataStore preferences, encrypted secrets,
│                  package backup/restore, on-demand asset repository
├── network/       LAN resolution, diagnostics, TCP probing, NextDNS client
├── adb/           Persistent ADB identity, connection lifecycle, STB inspector
├── service/       Ten-phase executor, backup archive reader, restore client, CWMP server,
│                  TLS identity provider, PEM handling, foreground services
└── ui/            Compose Material 3 Expressive shell, shared components and the four tabs
    ├── home/      Status overview and the next step
    ├── guide/     The four-step guided setup
    ├── upgrade/   Presets, customisation, live progress and results
    └── hub/       Remote, apps, voice and tools
```

## Licence

The application code in this repository is released under the terms of the repository licence.
The upstream projects that were inspected (`stb-enhance`, `0TV`, `Kadb`, `jiostb`, `FerroSTB`)
keep their own licences and are **not** redistributed here; their binaries are fetched on demand
from their original locations.
