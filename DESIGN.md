# Bootkit DESIGN.md

Standalone Android kernel flasher and GitHub Actions workbench (`com.dev.bootkit`). Pure Kotlin + Jetpack Compose Material 3.

## Design Read & Dials

Reading this as: Android kernel flasher and GitHub Actions workbench for root builders, in a warm Sumi-Kohaku tonal KernelSU/Miuix style.
Dial: `ENERGY 2 / RHYTHM 2 / MOTION 2`

- **Focal point per screen:**
  - **Flash:** Device & A/B slot status hero panel with immediate primary flash action beneath it.
  - **Releases:** Search/ROM filter bar leading directly into scannable release cards with semantic ROM/KMI tags.
  - **Actions:** Animated Runs/Workflows segmented switch leading into status-tagged run cards and workflow triggers.
  - **Settings:** Categorized tonal preference panels with live state values.
- **Identity motif:** Warm ink/washi tonal surface stepping (`background` -> `surface` -> `surfaceContainerHigh`), hairline `0.75dp` container rims, `6dp` semantic status tags (paired color + label, never color-only), tabular numerals (`tnum`) for versions/slots/sizes/run numbers, and a floating capsule bottom dock synced 1:1 with `HorizontalPager`.
- **One deliberate accent:** Burnished amber (`#8A4712` light / `#E5B474` dark, or Material You `primary` when Dynamic Color is enabled) reserved for the active slot, primary CTA, active dock indicator, and live CI status.

## Color Tokens & Verified WCAG AA Contrast

No decorative gradients, no glassmorphism blur stacks, no ambient glow, no floating shadows on cards. All static Light and Dark pairs below are computed against WCAG 2.x relative luminance.

### Light Theme (Warm Washi + Burnished Amber)

| Token | Hex | Verified Against | Contrast | Target |
|---|---|---|---|---|
| `background` | `#F4F0EA` | `onBackground` `#181512` | 16.02:1 | >= 4.5:1 |
| `surface` / `surfaceContainer` | `#FFFFFF` | `onSurface` `#181512` | 18.18:1 | >= 4.5:1 |
| `surfaceContainerLow` | `#FAF7F3` | `onSurface` `#181512` | 17.07:1 | >= 4.5:1 |
| `surfaceContainerHigh` | `#EAE4DC` | `onSurfaceVariant` `#554D45` | 6.56:1 | >= 4.5:1 |
| `surfaceContainerHighest` | `#DFD8CE` | `onSurface` `#181512` | 13.06:1 | >= 4.5:1 |
| `onSurfaceVariant` | `#554D45` | `surface` `#FFFFFF` / `background` `#F4F0EA` | 8.29:1 / 7.30:1 | >= 4.5:1 |
| `primary` | `#8A4712` | `onPrimary` `#FFFFFF` / `background` `#F4F0EA` | 7.02:1 / 6.19:1 | >= 4.5:1 |
| `primaryContainer` | `#F3DFC8` | `onPrimaryContainer` `#2E1505` | 13.22:1 | >= 4.5:1 |
| `outline` | `#6E665E` | `surface` `#FFFFFF` / `background` `#F4F0EA` | 5.64:1 / 4.97:1 | >= 3.0:1 |
| `outlineVariant` | `#D9D1C7` | structural hairline rim only | N/A | non-interactive |
| `error` / `errorContainer` | `#B3261E` / `#F9DEDC` | `#FFFFFF` / `#410E0B` | 6.54:1 / 12.77:1 | >= 4.5:1 |
| `ok` / `okContainer` | `#1A6B42` / `#DFF2E7` | `#FFFFFF` / `#134D2F` | 6.51:1 / 8.45:1 | >= 4.5:1 |
| `warning` / `warningContainer` | `#8C4A00` / `#FAEBD4` | `#FFFFFF` / `#5C3100` | 6.79:1 / 9.45:1 | >= 4.5:1 |

### Dark Theme (Sumi Charcoal + Burnished Amber)

| Token | Hex | Verified Against | Contrast | Target |
|---|---|---|---|---|
| `background` | `#11100E` | `onBackground` `#F2EFEA` | 16.58:1 | >= 4.5:1 |
| `surface` / `surfaceContainer` | `#191714` | `onSurface` `#F2EFEA` | 15.60:1 | >= 4.5:1 |
| `surfaceContainerLow` | `#151311` | `onSurface` `#F2EFEA` | 16.09:1 | >= 4.5:1 |
| `surfaceContainerHigh` | `#23201C` | `onSurfaceVariant` `#B8B0A6` | 7.57:1 | >= 4.5:1 |
| `surfaceContainerHighest` | `#2D2924` | `onSurface` `#F2EFEA` | 12.31:1 | >= 4.5:1 |
| `onSurfaceVariant` | `#B8B0A6` | `surface` `#191714` / `background` `#11100E` | 8.35:1 / 8.87:1 | >= 4.5:1 |
| `primary` | `#E5B474` | `onPrimary` `#140D06` / `surface` `#191714` | 10.20:1 / 9.47:1 | >= 4.5:1 |
| `primaryContainer` | `#3D2612` | `onPrimaryContainer` `#F6E3CA` | 11.29:1 | >= 4.5:1 |
| `outline` | `#8F867B` | `surface` `#191714` / `background` `#11100E` | 4.99:1 / 5.31:1 | >= 3.0:1 |
| `outlineVariant` | `#332E29` | structural hairline rim only | N/A | non-interactive |
| `error` / `errorContainer` | `#F2B8B5` / `#5A1D19` | `#191714` / `#F9DEDC` | 10.48:1 / 10.16:1 | >= 4.5:1 |
| `ok` / `okContainer` | `#5CC78E` / `#163826` | `#191714` / `#C5F2DA` | 8.53:1 / 10.50:1 | >= 4.5:1 |
| `warning` / `warningContainer` | `#F0B65E` / `#3E290D` | `#191714` / `#FCE2B8` | 9.84:1 / 10.94:1 | >= 4.5:1 |

## Shape, Spacing & Typography

- **Typography:** System sans-serif for legibility and small APK footprint; `FontFamily.Monospace` strictly for technical identifiers (kernel `uname`, SHA-256, partition block names, git refs/commits, task logs); `fontFeatureSettings = "tnum"` on numeric readouts and counters.
- **Shape hierarchy (no uniform pill-everything):**
  - `extraSmall` (`6dp`): semantic status tags.
  - `small` (`10dp`): buttons, inner interactive tiles, filter chips.
  - `medium` (`12dp`): segmented switch container, top-bar icon buttons, search bar, inline banners.
  - `large` (`16dp`): primary tonal panels and record cards.
  - `extraLarge` (`22dp`): modal bottom sheets.
  - `CircleShape`: reserved strictly for the floating bottom navigation capsule and status dots.
- **Spacing & tap targets:** `4dp` grid, `16dp` screen horizontal gutter, `16dp` panel padding, minimum `44dp` touch target height/width on every interactive control, and `LocalBottomBarPadding` clearance on every scrollable list so content never hides behind the floating dock.
- **Motion (`MOTION 2`):** Spring-driven 1:1 pager dock indicator, smooth segmented thumb transition, fade-only progress overlay on panels/dividers so lists never jump, and zero endless pulses or decorative loops.
