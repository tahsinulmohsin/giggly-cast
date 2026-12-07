# Giggly Cast

[![Release](https://img.shields.io/github/v/release/tahsinulmohsin/giggly-cast)](https://github.com/tahsinulmohsin/giggly-cast/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)
![Platform: Android TV 12–14](https://img.shields.io/badge/Android%20TV-12%E2%80%9314-3ddc84)
![ABI: armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555)

An AirPlay receiver for the Chromecast with Google TV 4K. iPhones, iPads and Macs see the TV in Screen Mirroring and can mirror their screen to it, with sound. It is open source (GPL-3.0) and built for this one device: 32-bit ARM only, hardware video decoding on the Amlogic S905D3G, and a small memory footprint so Google TV doesn't kill it in the background.

Status: version 1.0.1 is tested on a Chromecast with Google TV 4K (Android TV 14) mirroring from a MacBook Air, at about 58 fps in 1080p with roughly 10 ms of decode time on the TV. Mirroring from an iPhone and ALAC music streaming are built but not yet tried on hardware. See [CHANGELOG.md](CHANGELOG.md).

<img src="app/src/test/snapshots/images/io.github.gigglycast.ui_ScreensScreenshotTest_home_idle.png" alt="Giggly Cast home screen, ready for AirPlay">

## Screenshots

All screens run at the Chromecast's 1920x1080 output and are driven with the remote's D-pad; the focused control turns into a white pill.

| | |
|---|---|
| ![Ready for AirPlay](app/src/test/snapshots/images/io.github.gigglycast.ui_ScreensScreenshotTest_home_idle.png) | ![Mirroring from a device](app/src/test/snapshots/images/io.github.gigglycast.ui_ScreensScreenshotTest_home_mirroring.png) |
| Ready and listening on the network | Mirroring: the picture is on its own full-screen view |
| ![Receiver off, auto-open needs setting up](app/src/test/snapshots/images/io.github.gigglycast.ui_ScreensScreenshotTest_home_stopped_needsOverlay.png) | ![Error state](app/src/test/snapshots/images/io.github.gigglycast.ui_ScreensScreenshotTest_home_error.png) |
| Stopped, with the one-time auto-open fix for Google TV | An error says what went wrong and how to recover |
| ![Settings](app/src/test/snapshots/images/io.github.gigglycast.ui_ScreensScreenshotTest_settings.png) | ![Bangla](app/src/test/snapshots/images/io.github.gigglycast.ui_BanglaScreenshotTest_home_idle_bn.png) |
| Settings: name, start on boot, passcode, quality | The whole app in Bangla, set in Hind Siliguri |

These images are the app's own screenshot tests (`./gradlew verifyPaparazziDebug`), so they always match the code.

## Download

Get `giggly-cast-<version>.apk` from the [latest release](https://github.com/tahsinulmohsin/giggly-cast/releases/latest) and follow [Installing on a Chromecast with Google TV 4K](#installing-on-a-chromecast-with-google-tv-4k).

From 1.0.1 on, releases are signed with the project's release key. Its certificate SHA-256 fingerprint is:

```
CD:0B:E6:9A:AF:86:72:3C:DB:69:DF:1C:2E:1B:59:B1:23:98:AA:9F:37:18:CD:1A:79:10:CE:0B:28:04:D6:67
```

Check a download against it with `apksigner verify --print-certs giggly-cast-<version>.apk` (apksigner is in the SDK's build-tools). Version 1.0.0 was signed with a debug key, so going from 1.0.0 to a later version needs a one-time uninstall first (`adb uninstall io.github.gigglycast`, which also resets Giggly Cast's settings and pairing key). Later updates install over the top.

## What it supports

- Screen mirroring from iOS, iPadOS and macOS: H.264, or HEVC when the TV has a decoder for it, up to 1080p at 60 fps (720p60 can be chosen in Settings).
- Mirroring audio (AAC-ELD), AAC-LC, ALAC for audio-only AirPlay, and uncompressed PCM.
- An optional passcode (the iPhone asks for it before connecting).
- Start on boot, and automatic opening of the full-screen picture when a device connects.
- English and Bangla.

It does not support AirPlay video casting from apps (the "AirPlay" button inside YouTube and similar apps uses HLS, which is switched off), and it does not do AirPlay 2 multi-room audio.

## How it works

The AirPlay protocol itself (RTSP, pairing, FairPlay, decryption, RTP and NTP) is [UxPlay](https://github.com/FDH2/UxPlay)'s `lib/`, compiled with the NDK into `libgigglycast.so` and driven over JNI. The Kotlin side does the rest:

```
iPhone ──Bonjour──▶ NsdManager (MdnsAdvertiser)          ◀── TXT records built by the engine
       ──RTSP/RTP──▶ UxPlay engine (native, port 7000)
                       │ decrypted H.264/HEVC          │ decrypted AAC-ELD / ALAC / PCM
                       ▼                               ▼
                 VideoPipeline                   AudioPipeline
                 hardware MediaCodec,            MediaCodec AAC, native ALAC,
                 low-latency mode                low-latency AudioTrack
                       ▼
                 MirrorActivity (SurfaceView)
```

Everything runs inside a foreground service (`ReceiverService`) with a minimum-priority notification. The service holds a Wi-Fi multicast lock while it is running so the TV keeps answering Bonjour queries.

| Path | What is there |
|---|---|
| `app/src/main/java/io/github/gigglycast/airplay/` | Device identity, Bonjour advertising, session events |
| `app/src/main/java/io/github/gigglycast/media/` | Video and audio pipelines, NAL parsing, ALAC wrapper |
| `app/src/main/java/io/github/gigglycast/service/` | Foreground service, boot receiver, shared status |
| `app/src/main/java/io/github/gigglycast/ui/` | Home, Settings and mirror screens (Compose for TV) |
| `app/src/main/cpp/engine/` | JNI bridge to UxPlay, the Android dnssd backend, the ALAC JNI |
| `app/src/main/cpp/third_party/` | Vendored UxPlay, libplist and ALAC; prebuilt OpenSSL |
| `scripts/build-deps.sh` | Downloads, checks and cross-compiles OpenSSL and libplist |

## Building

### What you need

- macOS or Linux, with about 4 GB free disk space for the SDK pieces and the build.
- JDK 17 or 21. Gradle 8.11 does not run on newer JDKs; on macOS, `brew install openjdk@21` works.
- The Android SDK command-line tools.
- Android SDK Platform 35, NDK 27.2.12479018 and CMake 3.22.1.

Install the SDK pieces with `sdkmanager` (it lives in `<sdk>/cmdline-tools/latest/bin/`):

```bash
sdkmanager --install "platforms;android-35" "ndk;27.2.12479018" "cmake;3.22.1"
```

Tell Gradle where the SDK is, either through `ANDROID_HOME` or in `local.properties` at the project root:

```bash
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
```

### Native dependencies

The engine links against OpenSSL's libcrypto and libplist. `scripts/build-deps.sh` downloads OpenSSL 3.5.10 (checked against its published SHA-256) and libplist 2.8.1 (checked against a pinned SHA-256), then cross-compiles libcrypto for `armeabi-v7a` and `arm64-v8a`. It takes a few minutes and only needs to run once per checkout; the results go to `app/src/main/cpp/third_party/prebuilt/`, which git ignores.

```bash
ANDROID_NDK_ROOT="$HOME/Library/Android/sdk/ndk/27.2.12479018" scripts/build-deps.sh
```

To build only the Chromecast's ABI, name it:

```bash
ANDROID_NDK_ROOT="$HOME/Library/Android/sdk/ndk/27.2.12479018" scripts/build-deps.sh armeabi-v7a
```

### The APK

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
```

```bash
./gradlew assembleRelease
```

The APK is `app/build/outputs/apk/release/app-release.apk`, about 5.3 MB, with native code for `armeabi-v7a` only. Release builds are minified with R8 and the native libraries are stripped.

Release builds are signed with a keystore that is never stored in the repo. Point Gradle at yours with four properties, either in `~/.gradle/gradle.properties` or as environment variables:

```
GIGGLYCAST_STORE_FILE=/path/to/release.jks
GIGGLYCAST_STORE_PASSWORD=...
GIGGLYCAST_KEY_ALIAS=...
GIGGLYCAST_KEY_PASSWORD=...
```

Without them (a fork, for example) the release build falls back to the debug key and Gradle prints a warning. An APK signed with one key can't be installed over an app signed with another, so keep the keystore and its password backed up: losing them means users have to uninstall to get the next version.

The Chromecast runs a 32-bit userspace, so the default build is 32-bit only. Apple-silicon emulators are 64-bit only; for UI testing there, add `arm64-v8a` with:

```bash
./gradlew assembleDebug -Pemulator
```

### Tests

```bash
./gradlew testDebugUnitTest
```

This runs the JVM unit tests (TXT record parsing, NAL parsing, name clipping, device id format) and the Paparazzi screenshot tests, which render every home-screen state, the Settings screen and the Bangla layout at the Chromecast's 1920x1080 UI resolution. To compare the screens against the committed images in `app/src/test/snapshots/images/`:

```bash
./gradlew verifyPaparazziDebug
```

After an intentional UI change, re-record them with `./gradlew recordPaparazziDebug` and look at the new images before committing.

## Installing on a Chromecast with Google TV 4K

You need a computer with `adb` (part of the SDK platform-tools, or `brew install android-platform-tools`) on the same network as the TV.

### 1. Turn on developer options

On the TV, open Settings, then System, then About. Select "Android TV OS build" seven times, until a message says you are a developer.

### 2a. Android TV 14: wireless debugging

Check the version in Settings, System, About, "Android TV OS". On Android 14:

1. Open Settings, System, Developer options, and turn on Wireless debugging.
2. Open Wireless debugging. It shows the TV's IP address and port, for example `192.168.0.42:37215`. Note it; that is the connect port.
3. Choose "Pair device with pairing code". The TV shows a six-digit code and a second address with a different port, for example `192.168.0.42:41035`. That is the pairing port.

Pair once, using the pairing address and code from step 3:

```bash
adb pair 192.168.0.42:41035 123456
```

Then connect, using the address from step 2:

```bash
adb connect 192.168.0.42:37215
```

The ports change each time wireless debugging is turned on, so read them off the TV again after a reboot. Pairing only has to be done once per computer.

### 2b. Android TV 12: network debugging

Older builds have no wireless debugging screen. Turn on Settings, System, Developer options, USB debugging; the TV then accepts adb over the network on port 5555. Accept the "Allow debugging?" prompt on the TV the first time.

```bash
adb connect 192.168.0.42:5555
```

### 3. Install

```bash
adb install -r giggly-cast-1.0.1.apk
```

Use the path to the APK you downloaded from Releases, or `app/build/outputs/apk/release/app-release.apk` if you built it yourself.

`-r` replaces an earlier install and keeps its settings and pairing key.

### 4. Allow auto-open

Android won't let an app bring up a full-screen picture from the background unless it may "display over other apps". Giggly Cast's home screen has a Turn on button for this, but many Google TV builds hide that settings page. If the button can't open it, grant the permission from the computer:

```bash
adb shell appops set io.github.gigglycast SYSTEM_ALERT_WINDOW allow
```

Without it, mirroring still connects and plays sound, but you have to open Giggly Cast and choose Show picture yourself.

### 5. Use it

Open Giggly Cast from the Google TV home screen and select Start receiver. The status changes to "Ready for AirPlay." Turn on "Start when the TV turns on" in Settings if you want it running after every reboot without opening the app.

On the iPhone, open Control Center, choose Screen Mirroring, and pick the TV's name. The picture opens on the TV by itself. Press Back on the remote to leave the picture while audio keeps playing; Stop Mirroring on the iPhone ends the session.

To remove the app:

```bash
adb uninstall io.github.gigglycast
```

## Troubleshooting

Logs from a mirroring session (frame rate, bitrate, decode time, audio queue, connection events):

```bash
adb logcat -s ReceiverService AirPlaySession VideoPipeline AudioPipeline MdnsAdvertiser uxplay gigglycast-engine
```

The video pipeline logs a line like `in 59.8 fps, out 59.8 fps, 9.41 Mbit/s, decode 12.3 ms, dropped 0` every five seconds. If "out" stays well below "in", the decoder is the bottleneck; switch to 720p60 in Settings.

The TV doesn't appear in Screen Mirroring. Both devices must be on the same network and subnet. Guest networks and routers with "AP isolation" or "client isolation" block the multicast traffic Bonjour needs. On a Mac, this lists the receivers your network can see:

```bash
dns-sd -B _airplay._tcp
```

The picture lags noticeably behind the Mac or iPhone. Giggly Cast asks the TV for its low-latency game mode over HDMI (ALLM), but many TVs don't support that signal (a 2016 Sony, for example). Switch the TV's picture mode to Game for the Chromecast's HDMI input; TV picture processing otherwise adds 50 ms or more. On the receiver itself, decoding takes about 10 ms per frame, which the "decode" figure in the video stats confirms.

Two receivers with similar names show up. Other AirPlay receiver apps on the same TV (AirScreen, "AirPlay Receiver" and similar) announce themselves too. Pick the name set in Giggly Cast's Settings, or uninstall the others.

The iPhone connects but the TV stays on the Giggly Cast home screen. The auto-open permission is missing; see step 4 of the installation, or choose Show picture.

The status says the engine couldn't start. Something else on the TV is using TCP port 7000, or the app can't write its pairing key. The logcat lines tagged `uxplay` give the reason.

The receiver vanishes after a while. Google TV can still stop background apps when memory is tight. The service asks Android to restart it when that happens (it is a sticky foreground service), but Android decides when. If the TV is missing from Screen Mirroring, open Giggly Cast and select Start receiver.

## Licence

Giggly Cast is licensed under the GNU General Public License v3.0 (see `LICENSE`), because it includes UxPlay's GPL-3.0 code. OpenSSL, libplist, Apple's ALAC decoder and the fonts keep their own licences; `THIRD_PARTY_NOTICES.md` lists each one and the local changes made to vendored code, and their licence texts are in `licenses/` and next to each vendored library.

AirPlay, Apple TV, iPhone, iPad and Mac are trademarks of Apple Inc. Giggly Cast is an independent project and is not affiliated with Apple or Google.
