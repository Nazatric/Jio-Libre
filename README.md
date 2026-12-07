# JioEnhance Mobile

A native Android companion app for Reliance Jio set-top boxes (STBs). It runs on your phone,
talks to the TV over the local network, and gives you a safe, guided way to unlock, configure and
recover a Jio STB — the same tasks that the community `stb-enhance` scripts perform, but with
verification, rollback and an interactive UI instead of a shell script.

**Primary target:** `JMSD200A` (Amlogic S905X2, Android 11 / API 30, JioOS build `25.1.9`,
Seamless A/B). Secondary targets: `JMSB200A`, `JMSC200A`, `JHSD200`, `JHSC200`.

---

## What it does

The app is organised as four screens:

| Screen | Purpose |
| :--- | :--- |
| **1 — Welcome & Diagnostics** | Detect the phone's real LAN address (ignoring VPNs, WARP, Tailscale and cellular), resolve the STB, probe TCP 5555, and explain what is wrong in plain language. Includes an interactive simulation of the Jio TV screen so you can test a static-IP plan before touching the TV. |
| **2 — Guided Setup** | Configure the network, the optional NextDNS profile, the TLS identity for the lab CWMP server, and the CWMP endpoint. A genuine five-stage provisioning probe (DNS → TCP → TLS → Inform → InformResponse) shows exactly where a handshake stops. |
| **3 — 1-Click Setup Runner** | The ten-phase `stb-enhance` workflow as a guided runner: every phase is verified, every destructive action is journalled, and a safety backup of your packages and settings is taken first so the run can be rolled back. |
| **4 — Everyday TV Hub** | A virtual remote (including press-and-hold volume ramping), text entry, screenshots, an interactive ADB shell, quick system controls, APK sideloading from the device, the voice-command cheat sheet, and backup restoration. |

---

## Safety rules the app enforces

These are hard rules in the code, not suggestions:

* **Nothing restricted is bundled.** The upstream `stb-enhance` licence forbids unauthorised
  redistribution, so no upstream APK, `.ab` archive or private key is shipped in the app. Assets
  are fetched on demand from the documented upstream URLs, or imported by you through the Storage
  Access Framework. Every download is verified against a pinned SHA-256 digest, its size, its
  container structure and (for APKs) its signing certificate.
* **The carrier's TR-069 client stays enabled.** `com.jio.tr069client` must remain enabled because
  it preserves cold-boot ADB on the affected models. Core management, security, recovery, remote,
  IME, input and stock launcher packages are protected and are never removed.
* **Accessibility optimisation is opt-in and reversible.** The service is enabled only with an
  explicit user action and is restored together with the rest of the safety backup.
* **Monet is only reported as ready after it is installed *and* the Home activity has been
  verified** — not merely after the APK was pushed.
* **No impersonation of carrier infrastructure.** The CWMP server is a *lab* ACS for networks you
  own or are explicitly authorised to administer. It never impersonates `acs.oss.jio.com`, never
  forges a carrier identity and never relaxes the access controls of a production device.
* **TLS `certificate_unknown` / alert 48 is reported, not "fixed".** The Jio firmware pins the
  `RILROOTCA` anchor, so a locally generated certificate is refused. The app explains this
  accurately and never swaps in an unrelated certificate.
* **NextDNS rewrites are limited to hostnames you control.** Carrier production domains
  (`*.jio.com`, `acs.oss.jio.com`, `*.ril.com`, `*.reliancejio.com`) are refused outright, and
  the API key is stored encrypted and is never logged.
* **Rollback.** Every phase of the setup runner records what it changed, and the safety backup
  (tracked settings, package state, Home activity, accessibility services, notification listeners
  and private-DNS state) can be restored over ADB.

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
├── service/       Setup runner, backup archive reader, restore client, CWMP server,
│                  PEM/TLS handling, foreground services
└── ui/            Compose Material 3 Expressive shell and the four screens
```

## Licence

The application code in this repository is released under the terms of the repository licence.
The upstream projects that were inspected (`stb-enhance`, `0TV`, `Kadb`, `jiostb`, `FerroSTB`)
keep their own licences and are **not** redistributed here; their binaries are fetched on demand
from their original locations.
