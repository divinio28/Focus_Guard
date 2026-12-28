# Design system

Calm, trustworthy and motivating. The values live in `ui/theme/Theme.kt`.

## Colors

Dark only for now. Contrast ratios were calculated with the WCAG formula. Normal text needs 4.5.

| Use | Color | On | Ratio |
| --- | --- | --- | --- |
| Text | `#EAF0FB` | Navy `#0A1222` | 16.4 |
| Secondary text | `#A9B6CE` | Card `#131F36` | 8.0 |
| Electric blue | `#4C9BFF` | Navy `#0A1222` | 6.6 |
| Text on a blue button | `#06101F` | `#4C9BFF` | 6.8 |
| Selected item | `#D6E6FF` | `#1D3358` | 10.0 |
| Selected navigation label | `#4C9BFF` | Card `#131F36` | 5.8 |
| Outline (3.0 needed) | `#66789A` | Card `#131F36` | 3.7 |
| Notice | `#FFC79A` | Card `#131F36` | 10.9 |

Problems use a warm notice color, not an alarming red.

## Layout and type

- System font, 14 to 28 sp, and 56 sp for the countdown.
- Countdown digits have equal width, so they don't shift.
- 24 dp page margins, 20 dp between blocks, 20 dp card corners.
- Buttons are at least 56 dp high. Every page scrolls, so large text is never cut off.
- The navigation bar doesn't scroll. Its labels grow with the text size only as far as the longest one stays whole.
- On a wide, short screen, a running session puts the countdown beside its buttons.

## Behavior

- The week chart is drawn with boxes, and read aloud as one sentence.
- One primary button per screen. Secondary buttons have a 1.5 dp outline and normal text color.
- No animation for its own sake, no gradients, no badges or streaks.
- Screen readers hear the time left in minutes, not every second.
