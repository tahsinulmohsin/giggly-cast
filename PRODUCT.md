# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
A single household (the owner's family) using a Chromecast with Google TV 4K in the living room. They pick up an iPhone, iPad or Mac, open Screen Mirroring or AirPlay, and expect the TV to show it. They touch the Giggly Cast app on the TV rarely: once to set it up, then only to check status, rename the receiver, or restart it. Released as open source, so other Chromecast owners may install it, but the household is the reference user.

## Product Purpose
Turn a Chromecast with Google TV into an AirPlay receiver so Apple devices can mirror their screen and send audio to the TV. Success means it shows up in the iPhone's Screen Mirroring list, connects quickly, and mirrors at 60 fps with as little delay as the hardware allows. After setup, nobody should have to think about it.

## Positioning
Lightweight, open-source, and tuned for one device: 32-bit armeabi-v7a only, Amlogic S905D3G hardware decoding, small memory use so Google TV's low-memory killer leaves it alone. It isn't a cross-device media hub.

## Operating Context
- Used from the couch at 2–3 m, driven only by the Google TV voice remote's D-pad and OK button.
- Most sessions start on the iPhone. The TV app should come to the front by itself when mirroring starts and step back when it ends.
- Setup is sideloaded over Android 14 Wireless Debugging (adb pair / connect / install).

## Capabilities and Constraints
- AirPlay screen mirroring (H.264, optionally HEVC) and audio (AAC-ELD, ALAC, PCM). The target is 1080p60, with 720p60 as a fallback cap.
- Android TV 12–14 (API 31–34), Chromecast with Google TV 4K (Sabrina), 2 GB RAM, 32-bit userspace.
- A foreground service with a low-priority notification. Needs "Display over other apps" to launch the mirroring screen automatically.
- Settings: AirPlay name, Start on Boot, resolution/FPS cap, optional passcode.
- The native AirPlay stack comes from UxPlay (GPL-3.0). License implications are still open.

## Brand Commitments
- Name: **Giggly Cast**.
- Uses the Giggly Gadgets (gigglygadgetsbd.com) design language: Poppins (Latin) and Hind Siliguri (Bangla), signature red `#EE1C25` on ink `#141416`, the dark-mode token set, pill-shaped primary actions, 8/12/18/24 radii, and the ease-out curve `cubic-bezier(.23,1,.32,1)`. The owner set these as binding.
- Logo: a red ring "G" mark like the Giggly Gadgets mark, with a "GIGGLY CAST" wordmark.
- Store tie-in: only a small "by Giggly Gadgets" byline. No shop links, phone numbers or promotions in the app.

## Evidence on Hand
- Brand tokens were captured from gigglygadgetsbd.com's `:root` CSS variables (light and `[data-theme="dark"]`).
- No screenshots, testimonials or benchmark numbers exist yet. Don't invent latency or performance claims.

## Product Principles
1. Disappear when working: the TV app should matter only when something needs attention.
2. Status first: anyone on the couch should understand the receiver's state in one glance.
3. Never show a dead receiver: if it's advertised, it must actually work, and failures are stated plainly.
4. Every MB and every frame counts. Leanness is a feature, not an afterthought.

## Accessibility & Inclusion
- Readable from the couch: body text at least 16sp at 10 ft, high contrast, an obvious focus state on every focusable element.
- Bangla support: UI strings ship in English and Bangla (`values-bn`), with Hind Siliguri for Bangla text.
- D-pad only: every action works with arrow keys and OK.
