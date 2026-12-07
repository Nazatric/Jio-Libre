# JioEnhance Mobile

A native Android app that runs the [stb-enhance](https://github.com/Adityaraj3136/stb-enhance)
toolkit from a phone. It talks to a Reliance Jio set-top box over Wi-Fi, with no root, no PC
and no LAN cable.

Kotlin, Jetpack Compose with Material 3 Expressive, Kadb for ADB, OkHttp for downloads and
NextDNS, BouncyCastle for the upstream TLS chains.

## What it does

1. **TR-069 unlock** — the phone terminates TLS for `acs.oss.jio.com` on ports 8443, 9443 and
   7443 and answers the CWMP session with three separate `SetParameterValues` RPCs:
   `USBDebugging`, `DebugValidityDate` and `FOTA.Disable`. The STB then opens ADB on `:5555`.
2. **Full setup** — all ten phases of `1_CLICK_FULL_SETUP.sh` translated into native ADB
   calls: OTA and telemetry removal, carrier bloat, Monet launcher, accessibility, Jio SSO and
   voice, SmartRemoteService with `input_helper.dex`, Google Cast receiver, AdGuard DNS,
   essential apps and service start. A switch keeps `com.jio.tr069client` installed when you
   want ADB to reopen after a cold boot (recommended on JHS).
3. **Voice only** — `INSTALL_VOICE_AND_REMOTE_MAPPER.sh` as four phases.
4. **Debloat only** — `APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh` as five phases, including the
   extra store and hotel-launcher freezes that the full script does not perform.
5. **Extras** — per-APK download and install, a D-pad/media remote, a raw shell console,
   screenshots, and NextDNS rewrite management.

Every APK, DEX and backup is downloaded from the upstream repository at runtime and checked
for its magic bytes (`PK\x03\x04`, `dex\n`, `ANDROID BACKUP`) before use. Nothing is bundled
or stubbed.

## Requirements

- The phone and the STB on the same Wi-Fi network.
- A free [NextDNS](https://my.nextdns.io) profile with an API key, used to point
  `acs.oss.jio.com` at the phone's LAN address. The app creates and removes the rewrite.
- Android 8.0 or newer on the phone.

The STB caches DNS, so reboot it (or reconnect its network) after the rewrite is applied so
it contacts the phone. Accept the "Allow USB debugging?" prompt on the TV the first time.

## Hardware support

| Model | Family | CWMP branch | TLS chain |
| --- | --- | --- | --- |
| JMSD200A, JMSB200A, JMSC200A | JMS / JioOS 1.x | `Device.JSTB.*` | RILROOTCA |
| JHSD200, JHSC200 | JHS / JioOS 2.0 | `Device.JioSTB.*` | eMudhra |

If the first discovery returns no parameters or a fault, the engine retries the other branch
once. If both chains are rejected at the TLS handshake, the app reports that the firmware
likely patches TR-069 (STB-JHSD200-11.4.5, November 2026 or newer).

## Build

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

`compileSdk 37.1` (`platforms;android-37.1`), `build-tools;37.0.0`, JDK 21, AGP 9.3.2 with
built-in Kotlin, Gradle 9.7.1.

The release build uses the `JIOENHANCE_KEYSTORE_BASE64` secret (base64 of a JKS or PKCS12
keystore) together with `JIOENHANCE_KEYSTORE_PASSWORD`, `JIOENHANCE_KEY_ALIAS` and
`JIOENHANCE_KEY_PASSWORD` when they are set in the repository; otherwise it is signed with the
debug key so that CI artifacts remain installable.

GitHub Actions runs the unit tests, builds debug and release APKs, uploads them as artifacts,
and publishes a release for `v*` tags.

## Layout

```
app/src/main/java/com/jioenhance/mobile/
  adb/        Kadb session, identity and connect logic
  data/       catalog, plans, preferences, state buses, executor
  network/    CWMP engine and TLS server, PEM loader, NextDNS, probing
  service/    foreground TR-069 service with chain hot-swap
  ui/         Compose screens and theme
```

## Notes

- Upstream sends the three CWMP parameters as separate RPCs, so a rejected validity date
  cannot block `USBDebugging`. This app does the same.
- The upstream `sso_backup.ab` and GoogleCast APK do not exist in the repository; those steps
  are skipped or sourced from the app cache instead of pretending to download them.
- `kadb` 2.1.5 brings `spake2-java` from JitPack, which is why the settings file includes the
  JitPack repository.

## Disclaimer

For personal use on hardware you own. No root, no fastboot and no bootloader changes. You are
responsible for complying with the terms that apply to your device and service.
