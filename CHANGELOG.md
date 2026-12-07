# Changelog

Giggly Cast follows [semantic versioning](https://semver.org/). Each release's `versionCode` is `major * 10000 + minor * 100 + patch`.

## 1.0.1 (2026-12-07)

- Releases are now signed with the project's own release key instead of the debug key. Certificate SHA-256: `CD:0B:E6:9A:AF:86:72:3C:DB:69:DF:1C:2E:1B:59:B1:23:98:AA:9F:37:18:CD:1A:79:10:CE:0B:28:04:D6:67`.
- Upgrading from 1.0.0 needs a one-time `adb uninstall io.github.gigglycast` first, because Android won't replace an app signed with a different key. This resets Giggly Cast's settings and pairing key. Later updates install over the top.
- Build: release signing reads `GIGGLYCAST_STORE_FILE`, `GIGGLYCAST_STORE_PASSWORD`, `GIGGLYCAST_KEY_ALIAS` and `GIGGLYCAST_KEY_PASSWORD` from Gradle properties or the environment, and falls back to the debug key with a warning when they are absent.
- README: troubleshooting notes for TV game mode and for other AirPlay receiver apps on the same TV.

No changes to the receiver itself.

## 1.0.0 (2026-12-07)

First release. Tested on a Chromecast with Google TV 4K (sabrina, Android TV 14) mirroring from a MacBook Air: about 58 fps at 1080p, roughly 10 ms of decode time on the TV, with picture and sound.

Receiver
- AirPlay screen mirroring from iOS, iPadOS and macOS, using UxPlay's protocol engine compiled for 32-bit ARM.
- Bonjour advertising of `_airplay._tcp` and `_raop._tcp` through Android's NsdManager, with the TXT records taken from the engine so the announcement and the engine's `/info` reply always agree.
- A persistent device id and Ed25519 pairing key, created on first start.
- Optional passcode (AirPlay password mode).
- Foreground service with a minimum-priority notification, a Wi-Fi multicast lock, and start on boot.

Playback
- H.264 and HEVC on the Amlogic hardware decoder in low-latency mode, shown as soon as each frame decodes.
- No frame is ever dropped on the way into the decoder; frames that arrive while it is busy wait in a short queue. A decoder restart resumes from the last key frame without waiting for the sender.
- AAC-ELD and AAC-LC through MediaCodec, ALAC through Apple's reference decoder, and PCM, all into a low-latency AudioTrack that never runs more than 120 ms behind the picture.
- Full-screen mirror screen that opens on connect, letterboxes to the stream's shape, requests 60 Hz output and the TV's game mode (ALLM), and closes when the sender stops.

App
- Home and Settings screens in Compose for TV, in the Giggly Gadgets design language, with D-pad focus throughout.
- English and Bangla.
- Settings: AirPlay name, start on boot, 1080p60 or 720p60, passcode.

Known limits
- AirPlay video casting from apps (HLS) and multi-room audio are not supported.
- If OpenSSL reports an internal error, UxPlay's crypto code aborts the process; the service then restarts.
- The 1.0.0 APK on GitHub is signed with a debug key (fixed in 1.0.1).
