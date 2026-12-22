# Rayhunter MTK

[![CI](https://github.com/Glitchboi-sudo/rayhunter-mtk/actions/workflows/ci.yml/badge.svg)](https://github.com/Glitchboi-sudo/rayhunter-mtk/actions/workflows/ci.yml)

[Español](README.md) · [GPL-3.0 license](LICENSE) · [Changelog](CHANGELOG.md) · [Security](SECURITY.md)

Detect fake cell towers (IMSI catchers) on a rooted MediaTek phone while still using it as a phone.
**Based on the EFF's [Rayhunter](https://github.com/EFForg/rayhunter).**

> Independent project. Not made, endorsed or maintained by the EFF or MediaTek.

| Watch | Antenna | Alert | Recordings | Detectors |
|---|---|---|---|---|
| ![Scope with antennas](docs/img/vigilar.png) | ![Antenna details](docs/img/antena.png) | ![Null cipher alert](docs/img/alerta.png) | ![History](docs/img/grabaciones.png) | ![Detector list](docs/img/detectores.png) |

Screenshots use made-up data.

## Based on the EFF's Rayhunter

[Rayhunter](https://github.com/EFForg/rayhunter) is the Electronic Frontier Foundation's tool for detecting
IMSI catchers. It targets Qualcomm modems, where it reads `/dev/diag` from a mobile hotspot. Rayhunter MTK
takes its detection engine and brings it to rooted MediaTek phones, where LTE signalling comes from the
vendor's `md_monitor` service.

Reused from Rayhunter at the pinned revision `e9332b3` (Rayhunter 0.13.0 according to its `Cargo.toml`,
35 commits after the `v0.13.0` tag, GPL-3.0):

- the detectors and their alerting logic;
- the RRC and NAS decoders, and the NDJSON report format;
- the `orca.gif` and `eff.png` graphics from its interface.

Specific to this project: the root bridge over `md_monitor`, live capture, the native Rust engine that wraps
messages in GSMTAP/PCAP, and the Android app. See [docs/como-funciona.md](docs/como-funciona.md) for the
internals (in Spanish) and [THIRD_PARTY.md](THIRD_PARTY.md) for the exact provenance.

The EFF does not take part in this project or endorse it. "EFF" and its logo belong to the Electronic
Frontier Foundation and appear here because Rayhunter shows that indicator in its interface.

## What it does

- Reads the live LTE signalling (RRC and NAS) between the modem and the tower.
- Runs it through Rayhunter 0.13.0's 9 detectors and notifies you.
- Saves each session as PCAP, for Wireshark, and as an NDJSON report in Rayhunter's format.
- Tap an antenna for its details: signal chart, encryption, identity, shared networks, frequencies,
  activity, alerts and neighbours.
- Lets you set detectors, ntfy, WebDAV, location, minimum free space and indicators in the app.

It does not modify the modem, the boot process or any partition.

The interface is in Spanish.

## Requirements

You need all three:

- A MediaTek phone with `/vendor/bin/md_monitor` and `/vendor/bin/md_monitor_ctrl`.
- 64-bit Android 10 or later, with root available from `adb`.
- A SIM with LTE coverage.

To check that your phone has them:

    adb shell ls /vendor/bin/md_monitor /vendor/bin/md_monitor_ctrl

**Only tested on a Kozen K1352 (MT6768, Android 15 AOSP).** Other models may not work. If you test it,
open an issue with the result: it is the most useful help you can give the project.

## Install

The [v0.2.1 release](https://github.com/Glitchboi-sudo/rayhunter-mtk/releases/tag/v0.2.1) ships the APK and
`SHA256SUMS`. The bridge script lives in the repository, not in the release.

1. Download `rayhunter-mtk-0.2.1.apk` and `SHA256SUMS`, check the checksum (`sha256sum -c SHA256SUMS`) and
   install the APK: `adb install rayhunter-mtk-0.2.1.apk`
2. With the phone connected, download the bridge script and run it:

       curl -fsSLO https://raw.githubusercontent.com/Glitchboi-sudo/rayhunter-mtk/main/tools/start-bridge.sh
       sh start-bridge.sh

   You can also clone the repository and run `tools/start-bridge.sh`.
3. Open Rayhunter MTK and tap **Empezar a vigilar** (start watching). Listening begins after about 10 seconds.

Repeat step 2 after every reboot and every app update. It uses AOSP's `su 0 command` syntax. With Magisk
or KernelSU the app tries to start the bridge itself, which is untested.

To check that it works, enable the *Prueba* (test) detector, start watching, and toggle airplane mode.
You should get one low alert per tower. Disable it afterwards.

### Starting the bridge at boot (optional, custom image only)

On a rooted image whose AOSP `su` requires `su 0 command` (the app's `su -c` fails), the bridge can
start on every reboot from an init service. Two files, meant for a lab image (permissive SELinux
domain `u:r:su:s0`), kept in `tools/`:

- `rayhunter-bridge.rc` → `/system/etc/init/rayhunter-bridge.rc` (0644): service `rayhunter-bridge`,
  `class late_start`, `user root`, `seclabel u:r:su:s0`, `disabled`, and
  `on property:sys.boot_completed=1 → start`.
- `rayhunter-bridge.sh` → `/system/etc/rayhunter-bridge.sh` (0755): waits up to ~180 s for
  `pm path mx.rayhunter.mtk` to return an existing APK, yields if a socket `mx.rayhunter.mtk.bridge`
  is already listening, and runs `CLASSPATH=<base.apk> exec app_process /system/bin
  --nice-name=rayhunter-bridge mx.rayhunter.mtk.RootBridge daemon`.

The bridge then stays idle from boot (it does not power `md_monitor` until the app connects) and in
the app you only press **Empezar a vigilar**: no PC, no `adb`. On Magisk or KernelSU phones this is
not needed: the app launches the bridge with its own `su` (untested). The `u:r:su:s0` domain and the
SELinux rules belong to that lab image; on another one adjust the policy or install it through a
module/overlay.

## If you get an alert

An alert is a hint, not proof; low ones are usually false positives. Keep the recording and read
[Rayhunter's documentation](https://efforg.github.io/rayhunter/) to interpret it.

## Limits

- Mobile data must be on: on Wi-Fi the modem sleeps and the app wakes it with minimal traffic.
- LTE only. It detects nothing on 2G, 3G or standalone 5G.
- No alerts does not mean no IMSI catcher is nearby.
- Never tested against a real IMSI catcher. The IMSI request and null cipher detectors were checked with
  crafted messages.
- Battery use and sessions of many hours have not been measured.
- Uninstalling the app deletes the recordings.

## Privacy

Recordings may contain SIM and phone identifiers and the towers you were near. Do not attach them to
public issues. The app does not send your data unless you set up ntfy or WebDAV. To keep the modem awake
it looks up `example.com` over DNS; you can turn that off. Details in [PRIVACY.md](PRIVACY.md).

## Build

On Linux x86_64 with JDK 17, `git`, `curl`, `unzip` and a C compiler:

    tools/setup-toolchain.sh   # once; about 4 GB in ~/.local/share/rayhunter-mtk-toolchain
    ./build-native.sh          # Rust engine; first run fetches Rayhunter and takes about 3 minutes
    ./build-apk.sh             # creates rayhunter-mtk.apk

The APK is signed with your own key, created in `~/.config/rayhunter-mtk/signing.p12`. Android does not
update an app signed with another key: if you had the published APK installed, uninstall it first.

The engine tests (`tools/test.sh`) do not need the 4 GB toolchain: they use `cargo` from
`~/.local/share/rayhunter-mtk-toolchain` if present, otherwise the system one (CI uses Rust 1.98.0). The
script fetches Rayhunter with `git` on first run. Internals: [docs/como-funciona.md](docs/como-funciona.md)
(in Spanish). To contribute: [CONTRIBUTING.md](CONTRIBUTING.md). To report a security issue:
[SECURITY.md](SECURITY.md).

## License and credits

[GPL-3.0](LICENSE), like Rayhunter. Credits and the exact scope of what is reused are in
[THIRD_PARTY.md](THIRD_PARTY.md). Use it only to observe your own phone, and follow your local laws. No
warranty.
