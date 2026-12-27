# Riven design — Liquid Glass

Riven's interface follows the **Liquid Glass** direction set by [Lelonio/Square](https://github.com/Lelonio/Square): a light, softly tinted page; floating translucent white panes with bright hairline edges; exaggerated corner radii; one restrained accent; and editorial Inter typography where a big tight headline sits against small, wide-tracked labels.

Only the design language is borrowed. Riven keeps its own name, shield mark, palette accent and all of its own code.

## Tokens

| Token | Value | Use |
|---|---|---|
| `page` | `#F1F2F6` | Window and page base |
| `ink` | `#15161A` | Primary text, dark pills, icons |
| `ink_soft` | `#9915161A` | Secondary text |
| `ink_faint` | `#6615161A` | Hints, chevrons, inactive hints |
| `accent` | `#7C5CE6` | Selected nav item, blocked-tracker badge, progress, checked rows |
| `glass` | `#C7FFFFFF` | URL pill, shields button, tool cards |
| `glass_strong` | `#E0FFFFFF` | Floating nav bar, search pill |
| `glass_edge` | `#F2FFFFFF` | 1 dp bright hairline around glass |
| `hairline` | `#14000000` | Dividers and separators |
| ambient blobs | peach `#FFD0B8`, lilac `#7C5CE6`, cyan `#74D8F0` | Soft background wash behind the glass |

Depth comes from two sources only: wide, low-opacity shadows under floating panes and the bright 1 dp edge. There are no hard borders or opaque toolbars.

## Typography

- **Family**: Inter (bundled as `res/font/inter.ttf` and `assets/riven/fonts/inter.ttf`).
- **Display**: weight 800, tracking −0.05em, 46–64 px on the home page.
- **Headings**: 22–27 px, weight 800, tracking −0.035em.
- **Body / controls**: 14–16 px, weight 500–700.
- **Labels**: 10–11 px, weight 700, tracking 0.10–0.14em, uppercase.
- **Dialogs**: titles 25 px bold, rows 16 px, buttons 14.5 px bold.

## Native chrome

```
┌──────────────────────────────────────────┐
│ (shield) [🔍 URL                  ] (+) (🧩) │  circles 42 dp + glass URL pill
│           ────────────────────────       │  thin accent progress
│  ╭────────────────────────────────────╮  │
│  │                                    │  │  WebView in a 28 dp rounded white pane
│  │              page                  │  │  floating over the ambient backdrop
│  │                                    │  │
│  ╰────────────────────────────────────╯  │
│            [ ▶ 2 media streams ]         │  floating dark pill (auto media / download)
│  ╭────────────────────────────────────╮  │
│  │  ‹     ›     ⌂     ⊞     ≡         │  │  floating 70 dp glass navigation pill
│  │ Back  Fwd  Home  Tabs  Menu        │  │  selected item gets a brighter inner pill
│  ╰────────────────────────────────────╯  │
└──────────────────────────────────────────┘
```

- **Shields button**: circular glass. The shield outline turns accent and a small accent badge appears when trackers are blocked on the current page; it goes faint when blocking is off.
- **URL pill**: search glyph, borderless Inter input, `actionGo` keyboard action.
- **New-tab (+) circle**: `bg_shield_button.xml` glass circle with `ic_add`; top-right of the URL pill.
- **Extensions (puzzle) circle**: same glass circle with `ic_extensions` and an accent installed-count badge (hidden at zero).
- **Page pane**: `bg_page_card.xml`, 28 dp radius, clipped via `clipToOutline`, 6 dp elevation, 10 dp side margins.
- **Nav bar**: `bg_nav_bar.xml` (strong glass, 36 dp radius, 12 dp elevation). Five items in `bg_nav_item.xml`; the selected item gets `bg_nav_active.xml` (a brighter inner pill) and an accent icon. The Tabs label gains the tab count while more than one tab is open.
- **Home pane** is the only place where Home gets the selected pill; Back/Forward dim to 38% when they have nothing to do.
- **Floating overlay pills** (`bg_pill_dark.xml`, white 12.5 sp bold text): `media_chip` (92 dp from bottom, above the nav bar) appears only when the current page has detected streams; `download_chip` (136 dp) shows the lead active download's percent, filename and chunk count. They are hidden by default and sit centered over the page pane.

## Dialogs

Native `AlertDialog` is replaced by `GlassDialog`, a small builder that mirrors the subset of `AlertDialog.Builder` Riven uses. It renders a 92%-width, 30 dp radius translucent white panel (`bg_glass_panel.xml`) over a 30% scrim:

- 25 px bold title, 14 px secondary message.
- Optional custom view (filter and find inputs).
- Rows in a 50 dp-min-height list, pressed with a soft grey pill, checked rows tinted accent.
- Actions: primary is a dark ink pill with white text; secondary actions are glass pills. One or two actions sit in a row, three stack vertically so long labels stay readable and each is a full-width target.

## Home page

`home.html` is intentionally a **clean start page**, not a dashboard:

1. **Ambient backdrop** — peach, lilac and cyan blobs blurred 72 px behind everything.
2. **Minimal editorial header** — "NEW TAB" eyebrow and an oversized "Riven" wordmark (clamped 52–78 px, weight 800, tight tracking). Nothing else.
3. **Glass search pill** — one 64 dp pill: search glyph, borderless Inter input, dark circular arrow button. Submitting calls `RivenNative.search()` so the chosen search engine is respected.

There are no stats, quick-access cards or tool cards on the page; everything else lives in the top bar, bottom nav pill and menu. Without `RivenNative` (desktop preview), the pill degrades to a plain GET search form.

## Tab preview rail

The Tabs button opens a `GlassDialog` whose custom view is a horizontal `HorizontalScrollView` rail of cards (`bg_tab_card.xml`, active `bg_tab_card_active.xml` with accent stroke, 22 dp radius, 146 dp wide):

- **Preview** — `bg_preview.xml` 16 dp rounded frame holding a white-backed bitmap captured from `WebView.capturePicture()` (scaled to card width, clipped via `clipToOutline`), with a 24 dp dark circular `×` button (`bg_close_circle.xml`) overlaid top-right.
- **Title / host** — 13 sp bold single-line title and 10.5 sp soft host (or "New tab" / "Riven start" for the start page).
- **"+" card** — `bg_newtab_card.xml`, dashed hairline outline, big + and "New tab" label, opens a fresh tab and dismisses the rail.

Tapping a card selects that tab and dismisses; closing the only tab opens a fresh start page.

## In-page overlays

- **Reader** (`reader.js`): full-screen frosted `rgba(241,242,246,.94)` layer, sticky floating glass toolbar with "Reader" title and pill size controls, 720 px paper column, tight display headline, uppercase byline, rounded images and glass code blocks.
- **Translate toast** (`translate.js`): floating white glass pill with ink text above the bottom bars.
- **Starter extension badge**: light glass pill with accent brand text.

## Source attribution

- Visual direction: [Lelonio/Square](https://github.com/Lelonio/Square) (GPL-3.0). No Square code, Kotlin sources, artwork or icons were copied; the implementation here is original Android XML/Java/CSS.
- Typeface: [Inter](https://rsms.me/inter/), SIL Open Font License 1.1 — full text in [`licenses/Inter-OFL.txt`](../licenses/Inter-OFL.txt).
