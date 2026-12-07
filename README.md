# Jio Libre

A native Android app that runs the [stb-enhance](https://github.com/Adityaraj3136/stb-enhance)
toolkit from a phone. It talks to a Reliance Jio set-top box over Wi-Fi, with no root, no PC
and no LAN cable.

Kotlin, Jetpack Compose with Material 3 Expressive, Kadb for ADB, OkHttp for downloads and
NextDNS, BouncyCastle for the upstream TLS chains.

## What it does

1. **Guided unlock** — a live, state-driven guide for the phone hotspot, the NextDNS rewrite,
   the TV's Private DNS, the CWMP server and the ADB prompt. It does not repeat the factory
   reset, the skipped Jio login, the hidden Android Settings unlock or the hotspot pairing.
2. **TR-069 unlock** — the phone terminates TLS for `acs.oss.jio.com` on ports 8443, 9443 and
   7443 and answers the CWMP session with three separate `SetParameterValues` RPCs:
   `USBDebugging`, `DebugValidityDate` and `FOTA.Disable`. The STB then opens ADB on `:5555`.
   The app starts with eMudhra + `Device.JioSTB.*` and automatically retries RILROOTCA +
   `Device.JSTB.*` when the TV rejects the handshake.
3. **Full setup** — all ten phases of `1_CLICK_FULL_SETUP.sh` translated into native ADB
   calls: OTA and telemetry removal, carrier bloat, Monet launcher, accessibility, Jio SSO and
   voice, SmartRemoteService with `input_helper.dex`, Google Cast receiver, AdGuard DNS,
   essential apps and service start. Every switch is exposed with a plain-language description.
4. **Voice only** — `INSTALL_VOICE_AND_REMOTE_MAPPER.sh` as four phases.
5. **Debloat only** — `APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh` as five phases, including the
   extra store and hotel-launcher freezes that the full script does not perform.
6. **Extras** — per-APK download and install, a D-pad/media remote, a raw shell console,
   screenshots, and NextDNS rewrite management.

Every APK, DEX and backup is downloaded from the upstream repository at runtime and checked
for its magic bytes (`PK\x03\x04`, `dex\n`, `ANDROID BACKUP`) before use. Nothing is bundled
or stubbed.

## The unlock path

An unrooted Android app cannot bind UDP port 53, so the phone cannot be the STB's DNS server.
The reliable path is:

1. Turn on the phone hotspot and connect the STB to it. The hotspot must have real internet.
2. Create a free [NextDNS](https://my.nextdns.io) profile and an API key. The app creates the
   rewrite `acs.oss.jio.com → <phone hotspot address>`.
3. On the TV, set **Private DNS** to `<profile-id>.dns.nextdns.io`. If the TV has no Private
   DNS menu, use the two DNS servers under **Linked IP** on the NextDNS setup page.
4. Start the unlock server, then cold boot the STB (unplug the 12 V power for five seconds).
5. Accept the "Allow USB debugging?" prompt on the TV.

A static DNS pointing at the phone address will not work: the STB's DNS query has to reach
NextDNS, which is where the rewrite lives. Do not turn on the suite's AdGuard DNS switch until
you no longer need to unlock; it replaces NextDNS.

The app verifies the rewrite through the NextDNS API and re-checks it whenever the hotspot
address changes, because Android randomises the hotspot subnet.

## Hardware support

| Model | Family | CWMP branch | TLS chain |
| --- | --- | --- | --- |
| JMSB200A, JMSC200A | JMS / JioOS 1.x | `Device.JSTB.*` | RILROOTCA |
| JHSD200, JHSC200 | JHS / JioOS 2.0 | `Device.JioSTB.*` | eMudhra |
| JMSD200A | mixed JioOS 1.x / 2.0 | tries both | tries both |

The engine also retries the other CWMP branch when the first discovery returns no parameters
or a fault. If both chains are rejected at the TLS handshake, the app reports that the
firmware likely patches TR-069 (STB-JHSD200-11.4.5, November 2026 or newer).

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

GitHub Actions runs the unit tests, builds debug and release APKs and uploads them as
artifacts. It does not publish a GitHub release.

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
