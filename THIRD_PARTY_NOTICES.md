# Third-party software in Giggly Cast

Giggly Cast is licensed under the **GNU General Public License v3.0** (see `LICENSE`), because it
includes UxPlay's GPL-3.0 code. It bundles:

| Component | Version | Licence | Where | Used for |
|---|---|---|---|---|
| [UxPlay](https://github.com/FDH2/UxPlay) `lib/` | commit in `app/src/main/cpp/third_party/uxplay/UXPLAY_COMMIT` | GPL-3.0 (with LGPL-2.1 parts from RPiPlay / shairplay by Juho Vähä-Herttua, and playfair) | `app/src/main/cpp/third_party/uxplay/` | AirPlay protocol: RTSP/HTTP, pairing, FairPlay, RTP mirror + audio, NTP |
| [llhttp](https://github.com/nodejs/llhttp) (inside UxPlay) | as vendored | MIT | `third_party/uxplay/llhttp/` | HTTP parsing |
| [OpenSSL](https://www.openssl.org/) libcrypto | 3.5.10 (LTS) | Apache-2.0 | built by `scripts/build-deps.sh` into `third_party/prebuilt/` | AES, SHA, Ed25519, X25519, SRP big numbers |
| [libplist](https://github.com/libimobiledevice/libplist) | 2.8.1 | LGPL-2.1 | `third_party/libplist/` | Binary/XML property lists in the AirPlay control protocol |
| [Apple Lossless (ALAC) decoder](https://github.com/macosforge/alac) | master (decoder only) | Apache-2.0 | `third_party/alac/` | Audio-only AirPlay streams; Android has no platform ALAC decoder |
| [Poppins](https://fonts.google.com/specimen/Poppins), [Hind Siliguri](https://fonts.google.com/specimen/Hind+Siliguri) | Google Fonts | SIL OFL 1.1 | `app/src/main/res/font/` | UI typefaces |
| AndroidX / Jetpack Compose / Kotlin | see `gradle/libs.versions.toml` | Apache-2.0 | Gradle dependencies | App framework |

Local changes to vendored code:
- `third_party/uxplay/crypto.c`: on Android, `handle_error()` logs to logcat and aborts with
  the message instead of writing to stderr (which Android discards) and calling `exit()`.
- UxPlay's `lib/dns_sd` and `lib/mdnsd` backends are not included. `app/src/main/cpp/engine/dnssd_android.c`
  replaces them, and Android's NsdManager does the announcing.

"AirPlay", "Apple TV", "iPhone" and "Mac" are trademarks of Apple Inc. Giggly Cast is an
independent open-source project and isn't affiliated with or endorsed by Apple.
