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
| **Setup** | One page per step, in the order the steps have to happen, with an animation on every page and the exact presses the television needs. Six pages: turn the hotspot on, join the hotspot on the TV, make the box find this phone, restart the box, say yes to the debugging prompt, and you are done. Every button performs a real action and every page reports what really happened, not what the app hoped would happen. |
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
4. checks that no file imports the same simple name twice, which the compiler rejects,
5. checks that every Kotlin file has balanced brackets, which catches a broken paste early,
6. runs the unit tests and reports every failure as an annotation,
7. builds the debug and release APKs,
8. uploads both APKs, the test report and the build log as artifacts,
9. signs the release APK when the repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
   `KEY_ALIAS` and `KEY_PASSWORD` are configured.

`scripts/verify_upstream_assets.py` downloads the upstream assets and checks them against the
pinned SHA-256 digests and sizes; `scripts/check_import_clashes.py` and
`scripts/check_kotlin_balance.py` are the two static checks described above;
`scripts/emit_gradle_annotations.py` and `scripts/emit_test_report_annotations.py` turn a Gradle
log and the JUnit XML reports into GitHub annotations so a failure can be diagnosed without
downloading the log.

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
    ├── setup/     The page-by-page guided setup and its animations
    ├── upgrade/   Presets, customisation, live progress and results
    └── hub/       Remote, apps, voice and tools
```

---

## How the setup works with a phone hotspot

The whole setup is designed around one phone and one hotspot. Nothing needs a laptop, a root
phone or a second device.

**1. The phone is the hotspot.** Android makes the phone the gateway *and* the name server for
everything that joins it, so the box only has to be told to ask the phone. The app works out the
hotspot address on its own (`192.168.43.1` on most phones) and shows it.

**2. The box has to find the phone.** The box asks the internet where `acs.oss.jio.com` is. The
app offers two ways to answer that question:

* *The phone answers it.* The app runs a small DNS responder on the hotspot address that answers
  the provisioning name with the phone's own address and passes everything else on. Nothing else
  has to be changed on the television: leave the box on *Automatic*, because the hotspot hands
  out this phone as the name server. Android usually keeps the DNS port of the hotspot address
  for itself, and when it does the app says so plainly and moves on to the second way.
* *A rewrite service answers it.* With one NextDNS rule the provisioning name is answered with
  the address of this phone, and the app checks that rule before the television is touched. The
  box then needs a name server of its own, so the app shows the exact numbers to type into
  `IP settings → Static`.

**No USB stick is needed for either of those.** The prompt on the box says *Allow USB debugging?*
because that is the name Android gives the debugging service; it runs over Wi-Fi here, and the
phone opens the port from the network side. A stick is only ever needed for one thing: reaching
the *hidden* stock Android settings on a box that does not show them, which is what the second
route above requires when the box has to be given a static address. Even then the app lists the
routes that do not need one first — hold the `Settings` icon down for *Native settings*, or
`Settings → General → About → Details` and press OK ten times. The `MyMusic → Settings → Eject
USB → Internal storage → Apps → Settings` route is the last one, and it does need an empty stick
in the box.

**3. The box calls the phone.** The box only contacts the provisioning server while it starts, so
a cold power cycle (unplug from the wall, wait five seconds, plug back in) is part of the flow.
The phone answers the real TR-069 exchange — `Inform` → `InformResponse` with a session cookie →
`GetParameterValues(Device.JioSTB.)` → `SetParameterValues` for USB debugging → a second
`SetParameterValues` for the firmware updates →, when the box itself reported those parameters,
the downgrade permission and its validity date → `204 No Content` — and then probes port 5555.
The address of the box is taken from the call itself, so it never has to be typed in.

**The Jio account is not needed.** The voice button asks for a phone number because it is the
Jio assistant. The provisioning exchange does not use it, so the setup never asks you to sign in.

`Device.JioSTB.USB.DebugValidityDate` is deliberately **not** sent: firmware `25.1.9` answers
that parameter with CWMP fault `9007`, and a single rejected parameter would take the whole
task with it.

## Licence

The application code in this repository is released under the terms of the repository licence.
The upstream projects that were inspected (`stb-enhance`, `0TV`, `Kadb`, `jiostb`, `FerroSTB`)
keep their own licences and are **not** redistributed here; their binaries are fetched on demand
from their original locations.
