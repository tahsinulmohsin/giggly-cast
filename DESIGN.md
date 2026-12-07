# Giggly Cast: Design System

The Giggly Gadgets (gigglygadgetsbd.com) design language, translated for a 10-foot Google TV screen.
Source of truth in code: `app/src/main/java/io/github/gigglycast/ui/theme/Theme.kt` (`Gg`, `Motion`).

## Scene
A living-room TV, mostly in the evening, viewed from 2–3 m and driven only by a D-pad. That's why the
product theme is the site's **dark** token set, not a dark mode bolted onto a light design.

## Colour (site `:root[data-theme="dark"]`)
| Token | Hex | Job |
|---|---|---|
| `Gg.Bg` | `#0F1012` | Screen ground |
| `Gg.Card` / `Gg.Surface` / `Gg.Surface2` | `#17181B` / `#1D1E22` / `#26272C` | Panels, fields, unchecked tracks |
| `Gg.Line` / `Gg.Line2` | `#2B2D33` / `#3B3E45` | Hairlines, outlined pills |
| `Gg.Ink` | `#F3F4F6` | Headlines, and the **focused** pill/tile ground |
| `Gg.Text` / `Gg.Muted` | `#C8CAD0` / `#A2A5AD` | Body / labels |
| `Gg.Red` | `#EE1C25` | Primary action, headline accent, signature arc, mark |
| `Gg.RedInk` | `#FF6B71` | Red *text* on dark (errors, section titles) |
| `Gg.GreenInk` | `#4FD18A` | "Ready / listening" state |
| `Gg.InkOnLight` | `#141416` | Text on a focused white tile |

Strategy: restrained neutrals plus one committed red. Red appears in exactly four places: the primary pill,
the headline accent line, the hero arc, and the mark.

## Type
- **Poppins** 400/500/600/700 (Latin). **Hind Siliguri** 400/600 replaces it entirely when the locale is `bn`,
  with line height 1.45 instead of 1.25.
- Scale at 960×540 dp: display 36–52 sp SemiBold (−0.02 em), title 17–22 sp, body 16–19 sp. Nothing
  readable goes below 16 sp.
- Headline voice from the site hero: a white lead line, then the key word(s) in red on a second line
  ("Ready for / **AirPlay.**").

## Shape
Radii 8 / 12 / 18 / 24 (`RSm`, `R`, `RLg`, `RXl`). Actions are **pills** (fully rounded). Settings rows use 12;
the facts panel uses 18.

## Focus language (the one rule)
Whatever has D-pad focus becomes a **white (`Ink`) tile/pill with ink text** and scales up (pills 1.05, rows 1.02).
Pressing it scales to 0.97. It's the brightest object on a dark screen, so it's findable without relying on colour.
The primary pill also gets a soft red glow while focused.

## Motion
- Curves from the site: `Motion.Ease` = cubic-bezier(.23,1,.32,1), `Motion.EaseInOut` = (.77,0,.175,1).
- Durations: 120 (exits), 180, 260 ms (enters).
- **Authored moment:** a status change crossfades the headline. The new one rises 1/5 of its height on `Ease`
  over 260 ms; the old one leaves in 120 ms.
- **Beacon:** in Idle only, the status dot sends out a slow 2.2 s ring (eased growth with a fade).
- **Entry:** blocks stagger in 50 ms apart (12 dp rise + fade). Screen changes slide 1/12 of the width in
  the direction of travel.
- D-pad focus moves are never animated beyond tv-material's own focus scale.
- Animations off (`ANIMATOR_DURATION_SCALE == 0`): no movement and no beacon; fades only.

## Brand assets
- Mark: a red ring (stroke = 20% of its width) standing on a red bar, drawn in `GigglyMark`.
- Lockup: mark plus a stacked Poppins Bold "GIGGLY / CAST", drawn in `GigglyLockup`.
- Launcher banner: `res/drawable-xhdpi/tv_banner.png` (640×360), rendered from Poppins Bold.
- Store tie-in: only the small "by Giggly Gadgets" byline. No links, phone numbers or promotions.
