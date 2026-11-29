# Wallpaper + Premium screens — behaviour/layout spec (from Telegram Android, GPL, read-only reference)

Purpose: give a Compose engineer exact numbers to reproduce **chat wallpapers** (A) and the **Premium screens** (B).
No Telegram code, art, SVG patterns, 3D models or Lottie files are to be copied. Where Telegram uses an asset,
this doc only says *what it is, its size/parameters and where it comes from* (bundled vs server) so we can make our own.

Reference: `ref/tg` (sparse clone). Path shorthands used in `file:line` refs:

| Short | Real path |
|---|---|
| `ui/…` | `TMessagesProj/src/main/java/org/telegram/ui/…` |
| `msg/…` | `TMessagesProj/src/main/java/org/telegram/messenger/…` |
| `jni/…` | `TMessagesProj/jni/…` |
| `strings:N` | `TMessagesProj/src/main/res/values/strings.xml:N` |
| `assets/…` | `TMessagesProj/src/main/assets/…` |
| `TC:N` | `ui/ActionBar/ThemeColors.java:N` |

All sizes are dp, text sizes sp, unless stated.

---

# A. CHAT WALLPAPERS

## A.1 Data model

A wallpaper is one of (`ui/WallpapersListActivity.java:280-360`):

| Kind | Fields | Source |
|---|---|---|
| **Server wallpaper** `TL_wallPaper` | `slug`, `document` (image or pattern), `pattern:bool`, `dark:bool`, `settings{background_color, second_/third_/fourth_background_color, rotation, intensity(-100..100), blur, motion}` | `account.getWallPapers(hash)` (`WallpapersListActivity.java:1091-1092`) |
| **ColorWallpaper** (client) | `slug`, `color`, `gradientColor1..3`, `gradientRotation`, `pattern` (a server pattern wallpaper or null), `intensity` (float, -1..1), `motion`, `isGradient` | built locally (`:287-330`) |
| **FileWallpaper** | local image file, original file | gallery upload (`:913-930`, `WallpaperUpdater`) |
| **EmojiWallpaper** | `emoticon` | chat themes (`:280-285`) |

Special slugs (`ui/ActionBar/Theme.java:152-154`): `"d"` = DEFAULT_BACKGROUND_SLUG (built-in default), `"t"` = THEME (wallpaper embedded in a theme file), `"c"` = COLOR (plain colour/gradient).

Colour count semantics (used everywhere):
* 1 colour → solid fill.
* 2 colours → linear gradient at `rotation` (0/45/…/315), via `BackgroundGradientDrawable.getGradientOrientation(rotation)` (`Theme.java:9763-9776`), default 45° (`Theme.java:9658-9660`).
* 3 or 4 colours → **MotionBackgroundDrawable** "freeform" gradient (A.4). The 4th colour may be 0 (3-colour mode) (`jni/image.cpp:1146`).

Intensity semantics (`WallpaperCell.java:136-160`, `MotionBackgroundDrawable.java:440-470`, `Theme.java:4721-4726`):
* `intensity >= 0` → gradient drawn, pattern drawn **on top** with alpha `|intensity|/100`.
* `intensity < 0` → "inverted / dark" pattern: background is **black**, the gradient is visible **only through the pattern mask** (`ComposeShader(gradient, pattern, DST_IN)`), alpha `|intensity|/100` (`MotionBackgroundDrawable.java:453-462, 515-578`).
* In a light theme a negative intensity is used as positive (`Theme.getThemeIntensity`, `Theme.java:4721-4726`), and server wallpapers with negative intensity are **hidden from the list in light themes** (`WallpapersListActivity.java:1020, 1048, 1117, 1123`).

## A.2 Entry point and "Chat Background" list screen

Entry: Settings → Chat Settings → row **"Change Chat Background"** (`ThemeActivity.java:2784`, `ChangeChatBackground` = "Change Chat Background", `strings:2419`) → `new WallpapersListActivity(TYPE_ALL)` (`ThemeActivity.java:1227-1228`).

Screen types (`WallpapersListActivity.java:276-279`): `TYPE_ALL=0`, `TYPE_COLOR=1` (the "Set a color" sub-screen), `TYPE_CHANNEL_PATTERNS=2`, `TYPE_CHANNEL_CUSTOM=3`.

Title: TYPE_ALL → `ChatBackground` "Chat Background" (`:505`, `strings:2424`); TYPE_COLOR → `SelectColorTitle` "Select a color" (`:509`, `strings:2460`).
Action bar search (TYPE_ALL): hint `SearchBackgrounds` "Search Backgrounds" (`:690`, `strings:2440`); search-by-colour chips use 12 colours (`:231-244`: 0076ff, ff0000, ff8a00, ffca00, 00e432, 1fa9ab, 7300aa, f9bec5, 734021, 000000, 5c585f, ffffff; names Blue…White `:261-274`). Chip row height 60 (`:1740`), colour dot r=18 in a 50×62 cell (`:1425-1437`).

### Row order (TYPE_ALL) — `updateRows()` `WallpapersListActivity.java:1342-1379`

| # | Row | Cell | Text / icon | Action |
|---|---|---|---|---|
| 0 | uploadImageRow | TextCell | `SelectFromGallery` "Select from gallery" (`strings:840`), icon `msg_photos`, divider on (`:1839`) | open gallery picker (`:733-734`) |
| 1 | setColorRow | TextCell | `SetColor` "Set a color" (`strings:2462`), icon `msg_palette`, no divider (`:1841`) | push `WallpapersListActivity(TYPE_COLOR)` sharing `patterns` (`:735-738`) |
| 2… | wallpaper grid rows | WallpaperCell × ceil(n/columns) | thumbnails | open preview as bottom sheet (`:903-951`) |
| last-1 | resetRow | TextCell (no icon) | `ResetChatBackgrounds` "Reset Chat Backgrounds" (`strings:2425`) (`:1843`) | confirm dialog → `account.resetWallPapers` → reload (`:739-757`); positive button red (`text_RedBold`, `:756`) |
| last | resetInfoRow | TextInfoPrivacyCell | `ResetChatBackgroundsInfo` "Remove all uploaded chat backgrounds and restore the pre-installed ones." (`strings:2426`) | — |

Reset dialog: title `ResetChatBackgroundsAlertTitle` "Reset chat backgrounds", message `ResetChatBackgroundsAlert` "Are you sure you want to reset all chat backgrounds?" (`strings:2427-2428`), buttons Reset/Cancel.

TYPE_COLOR screen has no gallery/color/reset rows — only the grid (`:1342-1379`), filled by `fillDefaultColors()` (A.3).

### Grid geometry — `ui/Cells/WallpaperCell.java`

* Columns: 3 (phone portrait & tablets), 5 in phone landscape (`WallpapersListActivity.java:126, 1403-1410`).
* Outer horizontal padding 12, inter-item gap 3: `itemWidth = (width - 12*2 - 3*(cols-1)) / cols` (`WallpaperCell.java:377-378`); last column gets the remainder (`:383-385`).
* Item height: **180** for TYPE_ALL/channel types, **= itemWidth (square)** for TYPE_COLOR (`:379`).
* Row height = itemHeight + 12 if first row + (12 if last row else 3) (`:380`); first row top offset 12 (`:395`).
* Corner radius 16 only on the outer corners of the whole grid (first/last row × first/last column) (`:405-412`).
* Colour/file items get a 1px frame (`framePaint`, `WallpaperCell.java:75-80`; stroke width 1dp `WallpapersListActivity.java:481`).
* Selected item: centred circle r=20 in `serviceMessageColorBackup` + check icon (`WallpaperCell.java:81-87`).
* Long-press (server wallpapers only) → multi-select action mode with Forward / Delete (54-wide items) (`WallpapersListActivity.java:698-699, 881-901`); per-item checkbox 22×22 top-right inset 2 (`WallpaperCell.java:103`).
* Thumbnail resolution: thumb 100px (blurred `_b`), image 180×180 (`WallpaperCell.java:126-127`).

### Grid content and order (TYPE_ALL)

1. If the current theme contains a private wallpaper → "theme wallpaper" tile first (`WallpapersListActivity.java:1295-1302`).
2. A tile for the currently applied custom colour/pattern/file if it isn't otherwise in the list (`:1303-1333`).
3. The built-in default ("cats") tile: `ColorWallpaper("d", 0xffdbddbb, 0xff6ba587, 0xffd5d88d, 0xff88b884)`, intensity **0.34** (`:1165-1168`) — inserted at index 0 if it's selected (or list empty), else index 1 (`:1334-1338`).
4. Local colour wallpapers (id < 0) then server list (`:1103-1106`), sorted: selected first; in light themes slug `qeZWES8rGVIEAAAARfWlK1lnfiI` next; then `dark` wallpapers first when the theme is dark (and last when light), otherwise server order (`:1240-1290`).
* Server wallpaper with slug `fqv01SQemVIBAAAApND8LDRUhRU` (the server copy of the default pattern) is **skipped** — the bundled default replaces it (`:1010, 1107`).
* Server items with `pattern=true` are also collected into the `patterns` list used by the preview's pattern picker (`:1013-1016`).

Thumbnail rendering per kind (`WallpaperCell.java:128-215`):
* Photo wallpaper: image with blurred thumb.
* Pattern wallpaper, 3-4 colours: background = `MotionBackgroundDrawable(c1..c4, preview=true)`; pattern image on top with **BlendMode.SOFT_LIGHT** (API ≥29) at alpha `|intensity|/100`; if intensity<0 in dark theme, the gradient bitmap is drawn through the pattern instead (`:136-158`).
* Pattern, 1 colour: bg colour + pattern tinted `getPatternColor(bg)` with SRC_IN (`:148-153`).
* Default tile: bundled SVG `R.raw.default_pattern` rasterised to **100×180**, black, alpha 0.34 (`:180-185`).
* Colour (no pattern): 3-4 colours → MotionBackgroundDrawable; 2 colours → linear `BL_TR` gradient; 1 → solid (`:200-209`).

## A.3 Preset colour palette ("Set a color" grid) — `WallpapersListActivity.java:153-228, 446-456`

36 presets per mode; first 9 are 4-colour MotionBackground gradients, next 26 are single colours, the last is black. Single colours are created with rotation 45 (`:451`). No pattern on these (slug `"c"`).

Light (`defaultColorsLight`, `:153-189`):
```
4-colour: [dbddbb,6ba587,d5d88d,88b884] [8dc0eb,b9d1ea,c6b1ef,ebd7ef] [97beeb,b1e9ea,c6b1ef,efb7dc]
          [8adbf2,888dec,e39fea,679ced] [b0cdeb,9fb0ea,bbead5,b2e3dd] [daeac8,a2b4ff,eccbff,b9e2ff]
          [dceb92,8fe1d6,67a3f2,85d685] [eaa36e,f0e486,f29ebf,e8c06e] [ffc3b2,e2c0ff,ffe7b2,f8cece]
solid:    D3DFEA A5C5DB 6F99C8 D2E3A9 A4D48E 7DBB6E E6DDAE D5BE91 CBA479 EBC0B9 E0A79D C97870 EBB9C8
          E09DB7 D27593 DAC2ED D3A5E7 B587D2 C2C2ED A5A5E7 7F7FD0 C2E2ED A5D6E7 7FBAD0 D6C2B9 9C8882 000000
```
Dark (`defaultColorsDark`, `:192-228`):
```
4-colour: [1e3557,151a36,1c4352,2a4541] [1d223f,1d1832,1b2943,141631] [203439,102028,1d3c3a,172635]
          [1c2731,1a1c25,27303b,1b1b21] [3a1c3a,24193c,392e3e,1a1632] [2c211b,44332a,22191f,3b2d36]
          [1e3557,182036,1c4352,16263a] [111236,14424f,0b2334,3b315d] [2d4836,172b19,364331,103231]
solid:    1D2D3C 111B26 0B141E 1F361F 131F15 0E1710 2F2E27 2A261F 191817 432E30 2E1C1E 1F1314 432E3C
          2E1C28 1F131B 3C2E43 291C2E 1D1221 312E43 1E1C2E 141221 2F3F3F 212D30 141E20 272524 191716 000000
```
(Engineer note: these are plain hex numbers, fine to reuse as data; pick our own if we prefer.)

## A.4 MotionBackgroundDrawable — the 4-colour freeform gradient

File: `ui/Components/MotionBackgroundDrawable.java`; pixel generator is native `jni/image.cpp:1075-1211` (`Utilities.generateGradient`).

**Bitmap**: rendered at a tiny **60×80** px (portrait) or 80×80 (square previews) and scaled up with bilinear filtering to cover the bounds (center-crop, `max(w/bw, h/bh)`) (`MotionBackgroundDrawable.java:111-112, 129-134, 489-504`). Cache: 1 current + 1 "from" + 3 "to" bitmaps (`:44, 140-151`).

**Algorithm** (`jni/image.cpp`):
1. 8 anchor positions (x,y in 0..1, y later flipped `y = 1-y`) (`:1113-1122, 1083`):
   `(0.80,0.10) (0.60,0.20) (0.35,0.25) (0.25,0.60) (0.20,0.90) (0.40,0.80) (0.65,0.75) (0.75,0.40)`.
2. For phase `p` (0..7), colour *i* (0..3) sits at anchor `(p + 2*i) mod 8` (`gatherPositions`, `:1075-1086`).
3. Animating from phase `p+1` (wrapping) to `p`: each colour point is linearly interpolated with `progress` (`:1124-1129, 1182-1183`).
4. Per pixel: apply a swirl — `d = dist(pixel, centre)`, `theta = (0.35*d)^2 * 0.8 * 8`, rotate pixel coords about (0.5,0.5) by theta, clamp to 0..1 (`:1162-1173`).
5. Weight per colour = `max(0, 0.9 - dist(swirledPixel, colourPoint))^4`; output = Σ(w·c)/Σw (`:1176-1200`). 3-colour mode if 4th colour is 0 (`:1146`).

**Animation** (`MotionBackgroundDrawable.java`):
* `switchToNextPosition(fast)`: `phase--` (wraps 0→7), progress 0→1 over **500 ms** (300 ms if `fast`) (`:262-278, 745`), eased by `CubicBezier(0.33, 0.0, 0.0, 1.0)` (`:60, 750-751`). Ignored while a previous animation is running or when Lite Mode "chat background animations" is off (`:263-266`).
* `rotatePreview(back)` (preview screen, the ⟳ button): 2000 ms forward / 1000 ms back (`:229-237, 693`).
* Indeterminate mode (chat loading skeleton): continuous, full 8-phase cycle in **12 000 ms × 1/speedScale** (`:668-676`); ChatActivity uses speedScale **1.5** (`ui/ChatActivity.java:21282-21289`).

**When it moves**: every time a new **outgoing** message is added to the chat (`ChatActivity.java:26425-26427, 26558-26559`) → `rotateMotionBackgroundDrawable()` (`:26148-26169`), which also rotates the outgoing-bubble gradient (if the bubbles use a MotionBackground) in sync.
In the theme preview, the round "⟳" button rotates the icon by −45° over 300 ms EASE_OUT and calls `switchToNextPosition()` (`ThemePreviewActivity.java:1617-1640`); hint text `BackgroundAnimateInfo` "Colors will move when you send messages" (`:3994`, `strings:2443`).

**Lite mode / low power**: if `LiteMode.FLAG_CHAT_BACKGROUND` is off, the wallpaper is flattened into a static bitmap (`Theme.java:9809-9825`).

## A.5 Pattern tinting (exact formulas)

Patterns are **server documents** (`TL_wallPaper` with `pattern=true`, an SVG/PNG alpha mask, downloaded and rasterised to an ALPHA_8 bitmap, `Theme.java:9620-9636`; via `EmojiThemes.loadWallpaperImage`, `ui/ActionBar/EmojiThemes.java:520`). The only bundled pattern is the default one (A.6).

* Multi-colour (MotionBackground), API ≥ 29 (`useSoftLight`, `MotionBackgroundDrawable.java:47, 153-155`): pattern drawn with **BlendMode.SOFT_LIGHT**, colour **black** (`0xff000000`) for light gradients, **white** (`0xffffffff`) for dark gradients (`getPatternColor`, `:201-215`). Alpha = `|intensity|/100 × alpha × patternAlpha` (`:625`).
* Multi-colour, API < 29: SRC_IN colour = `getPatternColor(avg(c1..c4), alwaysDark=true)` with alpha forced to `0x64`; or `0x7fffffff` if dark (`:201-215`).
* "Dark" test: HSB brightness of the average of the colours `< 0.3` (`:189-199`).
* Solid / 2-colour bg (`msg/AndroidUtilities.java:5016-5027`), `getPatternColor(color, alwaysDark)`:
  ```
  hsb = RGBtoHSB(color)
  if (s > 0 || (0 < b < 1)): s = min(1, s + (alwaysDark ? 0.15 : 0.05) + 0.1*(1 - s))
  if (alwaysDark || b > 0.5): b = max(0, b * 0.65)       // darker pattern on light bg
  else:                        b = clamp(1 - b * 0.65)    // lighter pattern on dark bg
  return HSBtoRGB(h,s,b) & (alwaysDark ? 0x99FFFFFF : 0x66FFFFFF)   // alpha 0x99 / 0x66
  ```
  applied with `PorterDuff.SRC_IN` (`WallpaperCell.java:152-153`).
* Negative intensity: black canvas, then gradient shown through the pattern (DST_IN), alpha `|intensity|/100` (`MotionBackgroundDrawable.java:515-578`).
* Service-message bubbles (date pills, "Blurred/Motion" chips) take their colour from the wallpaper (`themeDelegate.applyChatServiceMessageColor`, `ThemePreviewActivity.java:2410, 4444-4449`).

## A.6 Default wallpapers (day / night)

**Day (default theme "Blue", accent id 99)**: accent background override `0x100000000` = "use default wallpaper" (`Theme.java:1771-1773`, `firstAccentIsDefault` `:3985-3986`) → `createDefaultWallpaper()` (`Theme.java:9832-9840`):
* MotionBackgroundDrawable colours **`#DBDDBB, #6BA587, #D5D88D, #88B884`** (`:9833`).
* Pattern = bundled **`res/raw/default_pattern.svg`** (≈507 KB SVG, a doodle-style tiled illustration) rasterised to screen size (min(w,h) × max(w,h)), colour black, scale-by-width (`:9834-9838`).
* Intensity **34** (`setPatternBitmap(34, …)`, `:9838`), tint = `getPatternColor()` → SOFT_LIGHT black (`:9839`).
* Last-resort fallback when nothing loads: solid `-2693905` = **#D6E4EF** (`Theme.java:9802-9805`).

**Night**: the default night theme is **"Dark Blue"** (`currentNightTheme`, `Theme.java:4027`; restored to Dark Blue on delete `:6775`). Its home accent is id 0 (`isHome`, `Theme.java:10214-10227`) = column 8 of the Dark Blue arrays (`Theme.java:4012-4024`):
* Accent `#3685FA`; background colours **`#0E141A, #172431, #0F171E, #141C2B`** (`:4016-4019`).
* Pattern slug **`fqv01SQemVIBAAAApND8LDRUhRU`** (same default doodle pattern, but fetched **from the server by slug**, `Theme.java:250-293`), rotation 0, intensity **38** (`:4021-4023`).
* Outgoing bubbles for Dark Blue home: gradient `#258DE5 → #4272DF → #8146D7 → #9F3EAA` (`Theme.java:1806-1810`).

**"Night" theme** (pure-black AMOLED, `night.attheme`, `chat_wallpaper=-15790320` = #0F0F10, `assets/night.attheme:392`): because of operator precedence in `isHome(a) && name=="Dark Blue" || name=="Night"` (`Theme.java:1806`), **every** Night accent gets: intensity **−0.57** (inverted pattern on black) and background colours **`#6C7FA6, #2E344B, #7874A7, #333258`** (`:1811-1816`).

## A.7 Wallpaper preview screen — `ui/ThemePreviewActivity.java`

Opened as a bottom sheet over the list (`WallpapersListActivity.java:937-963`, `transitionFromLeft`, occupies nav bar). Title `BackgroundPreview`/`WallpaperPreview` "Wallpaper" (`ThemePreviewActivity.java:1068-1070`, `strings:2430, 6531`). Two sample messages over the wallpaper: `BackgroundPreviewLine` / `BackgroundColorSinglePreviewLine` (`:4874-4876`); in a per-chat context the hint bubble `ChatBackgroundHint` "%s will be able to apply this wallpaper" (`:4961`, `strings:6521`).

### Toggle chips (row above the bottom buttons) — `:1557-1735`
Chip = `WallpaperCheckBoxView`: height **32**, width = longestLabel + 14·2 + 28 (`Components/WallpaperCheckBoxView.java:108-110`; `ThemePreviewActivity.java:1663`), text 14 (`WallpaperCheckBoxView.java:72`), 18×18 check box at x-offset, check stroke 2 (`:65, 77, 134-172`), background = service-message colour (wallpaper-tinted). Chips are centred with margins `width/2 + 10` (`ThemePreviewActivity.java:1664-1678`).

| Wallpaper kind | Chips (in order) | Behaviour |
|---|---|---|
| Photo / gallery image | `BackgroundBlurred` "Blurred", `BackgroundMotion` "Motion" (`:1584-1585`) | toggles |
| Colour / pattern (ColorWallpaper) | `BackgroundColors` "Colors", `BackgroundPattern` "Pattern", `BackgroundMotion` "Motion" (`:1580-1583`) | "Colors"/"Pattern" open bottom panels; "Motion" toggle (`:1684-1717`) |
| Default ("d") or theme wallpaper | no chips (`:1558-1570`) | — |

Plus, for gradients, a round **48×48 "⟳" button** in the middle (`:1597`, icon `bg_rotate_large`), visible only when `gradientColor1 != 0` (`:1591-1596`).

* **Blurred**: downscale to 450 px on the long side, stack-blur radius **12** (`msg/Utilities.java:131-146`); applied via `updateBlurred()` (`ThemePreviewActivity.java:3504-3524`). Stored as `isBlurred` (`Theme.java:1234, 1335`).
* **Motion (parallax)**: `WallpaperParallaxEffect` uses the **accelerometer** (SENSOR_DELAY_GAME) (`Components/WallpaperParallaxEffect.java:31-48`); wallpaper is scaled by `max((w+32)/w, (h+32)/h)` (`:54-57`) and offset by `pitch·16dp, roll·16dp` (`:106-107`). Toggling animates the scale (`animateMotionChange`, `ThemePreviewActivity.java:1688-1689`).

### Colours panel (`patternLayout[0]`) — ColorPicker
* Up to **4** colours for background (`colorPicker.setType(…, maxColorsCount=4, …)`, `ThemePreviewActivity.java:4088`; accent screen 2 / 4, `:2153, 2956, 2983`).
* Colour slots are 30×30 radio circles (r=15, ring stroke 3, inner inset 5) (`Components/ColorPicker.java:177-195`), spaced 30+13 (`:445-447`), "+" button adds a colour (1→2→3→4, `:407-431`), "−" removes (`:505-516`). Hex text field 91 wide pill r=16 (`:235-238`).
* Rotation of a 2-colour gradient is changed by the ⟳ button (`onColorsRotate`, `:1630`).
* Panel bottom bar (51 tall, `:1913`): **Cancel** (left) / **Apply** (`ApplyTheme` "Apply", `strings:2270`) (right), 15 bold, horizontal padding 21 (`:1915-1972`). Cancel restores all 4 previous colours + rotation (`:1928-1934`).

### Pattern panel (`patternLayout[1]`)
* Title `BackgroundChoosePattern` "Choose pattern" 20 bold, padding 21/6/21/8, at top 21, height 48 (`:1985-1997`, `strings:2446`).
* Horizontal pattern list, height **100**, at top 76, item gap 12, end padding 12 (`:2010-2021`); items come from the server `patterns` list (`WallpapersListActivity.java:946`). First item = "no pattern".
* `BackgroundIntensity` "Intensity" header at top 175 (`:2044-2046`, `strings:2447`); `SeekBarView` height 38 at top 211, side margins 5 (`:2048-2069`). Initial intensity **0.5** (`:308`).
* The seek bar becomes **two-sided (−1…+1)** only for 3-4-colour backgrounds in a dark theme (negative = inverted pattern) (`:4416-4419, 4459-4470`); when one-sided, a negative value is flipped positive (`:4112-4115`).
* Changing intensity: pattern alpha = |intensity|; negative uses the gradient-through-pattern mode (`updateIntensity`, `:2392-2412`).

### Night-mode dimming (photo wallpapers, per-chat only)
* Shown only when opened for a chat (`dialogId != 0`) with a day/night switch, and the wallpaper is a photo (not a pattern) (`:621-622`).
* Day/Night toggle in the action bar; one-time hints `PreviewWallpaperNight` "Preview this background in night mode." / `PreviewWallpaperDay` (`:629-650`, `strings:6527-6528`), shown up to 3 times.
* Dimming slider: container 222×76 (190+32 × 44+32) top-centre, padding 16, rounded 8 (`:1486-1520`); `SliderView.TYPE_DIMMING`, range **0 … 0.90** (`:1522-1538`). Visible only in dark preview (`:1541-1545`).
* Render: black overlay `alpha = 255 × dimAmount × progressToDarkTheme` (`:1428-1429`).
* Saved into the wallpaper's `intensity` (`:2691-2692`); in chat, a dark-theme photo wallpaper is dimmed by `settings.intensity/100` with a black DARKEN colour filter (`ChatBackgroundDrawable.java:97-99, 197-207`).

### Apply buttons (bottom) — `:1456-1483, 2414-2445`
Container padding 12 (+ nav bar), each button **48 tall**, max width 420 (`:1446-1457`), "glass" blur buttons with press-scale 0.033 (`:1460-1461`).

| Context | Button(s) | String |
|---|---|---|
| Global (Settings) | 1 button | `ApplyWallpaper` "Set Background" (`:2439`, `strings:7569`) |
| Private chat (`dialogId > 0`, not self, no server wallpaper yet) | top: `ApplyWallpaperForMe` "Apply for Me"; bottom: `ApplyWallpaperForMeAndPeer` "Apply for Me and %s" (first name), prefixed with a lock icon if not Premium (`:1464-1479`, `:2416`, `strings:7566-7567`). Buttons stacked: first at bottomMargin 58 (48+10), second at 0 (`:1478-1479`). |
| Channel / group (`dialogId < 0`) | `ApplyWallpaperForChannel` "Apply for %s"; with "Level N required" lock sub-text when boost level too low (`:2417-2433`, `strings:7568`) |

Logic (`applyWallpaperBackground`, `:2450-2477`): "for both" without Premium → `PremiumFeatureBottomSheet(PREMIUM_FEATURE_WALLPAPER)` (`:2474-2476`); channel below boost level → `LimitReachedBottomSheet(TYPE_BOOSTS_FOR_CUSTOM_WALLPAPER)` (`:2451-2469`). Photo saved as JPEG q87 (`:2496`).

## A.8 Per-chat wallpaper and chat themes

* Server call `messages.setChatWallPaper(peer, wallpaper|id, settings, for_both, revert)` (`msg/ChatThemeController.java:674-760`); `for_both` = Premium "Wallpaper for Both Sides". Result is a service message `messageActionSetChatWallPaper{wallpaper, for_both}` (`ThemePreviewActivity.java:5691-5694`), stored in `UserFull.wallpaper` / `ChatFull.wallpaper` (`ChatThemeController.java:681-704`).
* Remove: `clearWallpaper()` (same TL, `revert` optional) (`:670-711`).
* Rendering: `ui/ChatBackgroundDrawable.java` — patterns/colour → MotionBackgroundDrawable with pattern at `settings.intensity` (`:101-113`); photos → image with filter `"{w}_{h}_wallpaper"` (or `150_150` in previews) (`:114-135`); thumbnails from stripped thumb or 20×20 colour/gradient bitmap (`:150-182`); dark-theme dimming (A.7).
* **Chat theme sheet** (`ui/Components/ChatThemeBottomSheet.java`, opened from chat menu): title `SelectTheme` "Select theme" (`:160`, `strings:5259`); back 44×44 and day/night 44×44 buttons in header (`:179, 210`); horizontal theme list height **104** at top 44, side padding 12 (`:227, 274-276`). Themes = server emoji themes `account.getChatThemes` (`ChatThemeController.java:116-135`), first item "no theme" stub (`EmojiThemes.createChatThemesDefault`, `EmojiThemes.java:129-135`).
  * Main button (48 tall, margins 16/162/16/16, radius 6, `featuredStickers_addButton`, text 15 bold) (`:279-310`): `ChatApplyTheme` "Apply Theme" / `ChatResetTheme` "Reset Theme" (`:419-421`, `strings:5260-5261`); when no change → link-style `ChooseBackgroundFromGallery` "Choose Wallpaper from Gallery" or `ChooseANewWallpaper` "Choose a New Wallpaper" (`:288-292`, `strings:6514-6515`).
  * Second row (top 214): `RestToDefaultBackground` "Remove Wallpaper" (red, `:323-341`, `strings:6523`) or hint `ChatThemeApplyHint` "Theme will also be applied for %s" (`:343-356`, `strings:6516`).
  * Gallery picker inside the sheet has a bottom button `SetColorAsBackground` "Set a Color as Wallpaper" 48 tall (`:1617-1648`, `strings:6524`); `ChooseBackground` "Choose background" (`:1446`).

## A.9 Wallpaper strings (key → English)

| Key | English | strings.xml |
|---|---|---|
| ChangeChatBackground | Change Chat Background | 2419 |
| ChatBackground | Chat Background | 2424 |
| SelectColorTitle | Select a color | 2460 |
| SelectFromGallery | Select from gallery | 840 |
| SetColor | Set a color | 2462 |
| ResetChatBackgrounds | Reset Chat Backgrounds | 2425 |
| ResetChatBackgroundsInfo | Remove all uploaded chat backgrounds and restore the pre-installed ones. | 2426 |
| ResetChatBackgroundsAlertTitle | Reset chat backgrounds | 2427 |
| ResetChatBackgroundsAlert | Are you sure you want to reset all chat backgrounds? | 2428 |
| SearchBackgrounds | Search Backgrounds | 2440 |
| SearchByColor | Search by color | 2439 |
| BackgroundSearchColor | Color: | 2441 |
| BackgroundPreview / WallpaperPreview | Wallpaper | 2430 / 6531 |
| BackgroundBlurred | Blurred | 2417 |
| BackgroundMotion | Motion | 2418 |
| BackgroundColors | Colors | 2442 |
| BackgroundPattern | Pattern | 2445 |
| BackgroundChoosePattern | Choose pattern | 2446 |
| BackgroundIntensity | Intensity | 2447 |
| BackgroundAnimate | Animate | 2444 |
| BackgroundAnimateInfo | Colors will move when you send messages | 2443 |
| ApplyTheme | Apply | 2270 |
| ApplyWallpaper | Set Background | 7569 |
| ApplyWallpaperForMe | Apply for Me | 7566 |
| ApplyWallpaperForMeAndPeer | Apply for Me and %s | 7567 |
| ApplyWallpaperForChannel | Apply for %s | 7568 |
| ChatBackgroundHint | %s will be able to apply this wallpaper | 6521 |
| PreviewWallpaperDay | Preview this background in day mode. | 6528 |
| PreviewWallpaperNight | Preview this background in night mode. | 6527 |
| ColorPickerBackground / ColorPickerMainColor / ColorPickerMyMessages | Background / Accent Color / My Messages | 2330 / 2329 / 2331 |
| SelectTheme | Select theme | 5259 |
| ChatApplyTheme / ChatResetTheme | Apply Theme / Reset Theme | 5260 / 5261 |
| ChooseBackgroundFromGallery | Choose Wallpaper from Gallery | 6514 |
| ChooseANewWallpaper | Choose a New Wallpaper | 6515 |
| RestToDefaultBackground | Remove Wallpaper | 6523 |
| ChatThemeApplyHint | Theme will also be applied for %s | 6516 |
| SetColorAsBackground | Set a Color as Wallpaper | 6524 |
| ThemeAlsoAppliedForHint / ThemeAlsoDisabledForHint | Theme will be also applied for **%s**. / …disabled for **%s**. | 5281 / 5282 |

## A.10 Art provenance (what we must replace)
* `res/raw/default_pattern.svg` — **bundled**, Telegram's doodle pattern (copyrighted art). Replace with our own tiling alpha-mask SVG.
* All other patterns and photo wallpapers — **server** (`account.getWallPapers`, slugs, documents). We need our own catalogue/host.
* Icons `msg_photos`, `msg_palette`, `msg_background`, `bg_rotate_large`, `ic_gallery_background` — bundled drawables; use Material icons.
* The colour presets and the gradient algorithm are numeric data / math only.

---

# B. PREMIUM SCREENS

## B.1 Settings entry row

`SettingsActivity.java:815-817`: row id 11, icon `settings_premium` (star) on a 28×28 tile with vertical gradient **top `#B659FF` → bottom `#617CFF`**, title `TelegramPremium` "Telegram Premium" (`strings:5744`). Hidden when `premiumFeaturesBlocked()` (server appConfig). Row layout (`SettingCell`, `SettingsActivity.java:1279-1335`): icon 28 (glyph 24) at left margin 18, title 16, subtitle 13 (+4 top), text left margin 18 / right 20. Neighbours: Telegram Stars (`#EFA612→#E77512`), Telegram Business (`#F45255→#DF3955`), Send a Gift (`#F38B31→#E26314`) (`:820-833`). Tap → `new PremiumPreviewFragment("settings")` (`:949`).

## B.2 "Telegram Premium" screen — `ui/PremiumPreviewFragment.java`

### Background
* Full-screen animated 4-stop linear gradient `PremiumGradientTools(premiumGradientBackground1..4)` (`:263`) drawn behind everything (`:731-741`).
  * Light defaults: **#55A5FF, #A767FF, #DB5C9D, #F38926** (`TC:852-855`), stops **0, 0.5, 0.78, 1** (`Components/Premium/PremiumGradient.java:257-258`).
  * Direction: from (0,1)→(1.5,0) of a 100-unit box (bottom-left to beyond top-right) (`PremiumGradient.java:169`), scaled to width × **2×height** and shifted up by the gradient height (`:211-221`).
  * Motion: x-offset `−width × 0.1 × progress`, `progress` ping-pongs between 1 and 3 in steps of 16/1000 per frame (≈2 s each way at 60 fps) (`PremiumPreviewFragment.java:657-668, 731`).
  * Night (`assets/night.attheme:287-290`): bg1 #03080F, bg2 #020207, bg3 #000000, bg4 #000000. Dark Blue (`assets/darkblue.attheme:275-278`): #212635, #151A21, #131A21, #161922.
* Title/subtitle text colour `premiumGradientBackgroundOverlay` = **white** (`TC:856`, `:2237-2238`).

### Header (BackgroundView, `:1748-1960`)
| Element | Spec |
|---|---|
| 3D icon | `GLIconTextureView`, **190×190** (175 for Business) centred (`:1760-1762`). OpenGL star model `assets/models/star.binobj` + texture `assets/flecks.png` (bundled; Business uses coin models) (`Components/Premium/GLIcon/Icon3D.java:100-112, 254`). Interactive: drag to spin. |
| Star particles | `StarParticlesView` behind the icon: **200 / 100 / 50** particles for high/avg/low device class (`Components/Premium/StarParticlesView.java:69-75`), star rect 140×140 centred on the icon (`:121-136`), size1=4, rotate + blur on (`:110-118`), colour `premiumStartSmallStarsColor` = white α90 (`TC:861`; night #8180FF `night.attheme:379`). Fades with scroll (`:716`). |
| Title | `TelegramPremium` "Telegram Premium" (or `TelegramPremiumSubscribedTitle` "You are all set!" after purchase), **22 bold**, centred, margins L16 T20 R16 (`:1789-1793, 2076`; `strings:5744, 5746`). Collapses into the action bar on scroll. |
| Subtitle | `TelegramPremiumSubtitle` "Go **beyond the limits**, get exclusive features and support us by subscribing to **Telegram Premium**." (premium users: `TelegramPremiumSubscribedSubtitle` "Thank you for subscribing to **Telegram Premium**.\nHere's what is now unlocked."), **14**, line spacing +2, centred, margins L16 T7 R16, width ≤ screen − 42 balanced in two halves (`:1795-1799, 2077-2082`; `strings:5745, 5747`). |
| Plan picker | RecyclerView in a **rounded-16** card, colour `dialogBackground`, margins L12 T16 R12 B4 (`:1801-1819, 1958`). Hidden if ≤1 tier, billing unavailable or already premium-max (`:2083-2085`). |

### Plan (tier) rows — `Components/Premium/PremiumTierCell.java`
* Height **58** (50 if no per-year line) (`:218, 233`), padding 4/8/4/8 (`:106`).
* Radio check 28 at left 8 (`:41-42, 151, 219`), text starts 12 after it.
* Title 16: `PremiumTierAnnual` "Annual" / `PremiumTierSemiannual` "Semiannual" / `PremiumTierMonthly` "Monthly" (`:74, 261-267`; `strings:5760-5762`).
* Discount badge 14, padding 3, rounded **6**, filled with tier gradient `premiumGradient1→premiumGradient2` vertical across all tiers (`PremiumPreviewFragment.java:506-513, 1851-1857`), text `GiftPremiumOptionDiscount` "-%1$d%%" (`strings:5702`).
* Second line 14: strikethrough regular yearly price + `PricePerYear` "%1$s/year" (`strings:5705`) or `YourCurrentPlan` "your current plan" (`strings:6286`).
* Right: `PricePerMonthMe` "%1$s/month" 15 (`:101, 285`; `strings:5704`).
* Default selection: the 12-month tier (`PremiumPreviewFragment.java:2056-2068`). Tiers come from `help.getPremiumPromo().period_options` (`:1988-2010`) joined with Google Play product details (`:2026-2054`).

### Feature list (rows after the header)
Rows: padding row, N features, status row (server `premiumPromo.status_text` with entities, text white 75 %, links white) (`:1429-1453, 1618-1640`), bottom padding. The list sits on a sheet tinted `dialogBackground` (`sheet_shadow_round`, `:570-573`).

**PremiumFeatureCell** (`ui/PremiumFeatureCell.java:48-79, 143-145`):
| Part | Spec |
|---|---|
| Icon tile | **28×28** at left 18, top 12 (`:72`); rounded-rect **r=10** filled with the list gradient (below) (`PremiumPreviewFragment.java:1561-1568`); in dark themes plus a 1dp gradient stroke white α0x4D→0→α0x1A over 28dp (`:527-529, 1570-1580`). Glyph = white vector drawable (no tint). |
| Title | 15 **bold**, `windowBackgroundWhiteBlackText` (`:56-60`) |
| Description | 14, `windowBackgroundWhiteGrayText`, line spacing +2, 1dp above (`:62-66`) |
| Text block | margins L62 T8 R48 B9 (`:68`) |
| Chevron | `msg_arrowright` 24×24, right 18, centred, tint `switchTrack` (`:74-78`) |
| Divider | from x=62 to right edge, 1px (`:143-145`) |
| Emoji Status row (if premium) | chevron hidden, current emoji status 24dp drawn at right 21 (`:82-101, 125-141`) |

**Icon gradient across the list** (`PremiumPreviewFragment.java:530-543, 1411-1427, 1561-1568`): ONE vertical `LinearGradient` spanning the total height of all feature rows; each tile samples it at its own y. Stops:

| pos | key | default colour |
|---|---|---|
| 0.00 | premiumGradient4 | **#F38926** (orange) |
| 0.32 | premiumGradient3 | **#DB5C9D** (pink) |
| 0.50 | premiumGradient2 | **#A767FF** (purple) |
| 0.70 | premiumGradient1 | **#55A5FF** (blue) |
| 1.00 | premiumGradient0 | **#4ACD43** (green) |

(`TC:846-850`.) So with ~26 rows: row 1 ≈ orange, row ~8 pink, ~13 purple, ~18 blue, last green. Compose: compute `t = (rowTop + 14dp) / totalHeight` and lerp these stops.

### Feature order (default client order) — `PremiumPreviewFragment.java:990-1029`

Order is then **filtered and re-sorted by the server**: appConfig `premium_promo_order` (array of server keys, `msg/MessagesController.java:2900-2905`); features missing from that array are removed (release builds), the rest sorted by array index (`:1021-1029`). Server key ↔ type map: `:270-365`.

| # | Type (server key) | Icon drawable | Title key → English | Subtitle key → English | strings |
|---|---|---|---|---|---|
| 1 | LIMITS (`double_limits`) | msg_premium_limits | PremiumPreviewLimits → Doubled limits | PremiumPreviewLimitsDescription → Up to %1$d channels, %2$d folders, %3$d pins, %4$d public links, %5$d accounts and more. (args = server limits `channelsLimitPremium`, `dialogFiltersLimitPremium`, `dialogFiltersPinnedLimitPremium`, `publicLinksLimitPremium`, 4) | 5665-5666 |
| 2 | STORIES (`stories`) | msg_filled_stories | PremiumPreviewStories → Upgraded Stories | …StoriesDescription → Priority order, stealth mode, permanent views history and more. | 6872-6873 |
| 3 | UPLOAD_LIMIT (`more_upload`) | msg_premium_uploads | PremiumPreviewUploads → 4Gb Upload Size | …UploadsDescription → Increased upload size from 2Gb to 4Gb per document, unlimited storage overall. | 5667-5668 |
| 4 | DOWNLOAD_SPEED (`faster_download`) | msg_premium_speed | PremiumPreviewDownloadSpeed → Faster Download Speed | …Description → No more limits on the speed with which media and documents are downloaded. | 5669-5670 |
| 5 | VOICE_TO_TEXT (`voice_to_text`) | msg_premium_voice | PremiumPreviewVoiceToText → Voice-to-Text Conversion | …Description → Ability to read the transcript of any incoming voice message. | 5784-5785 |
| 6 | ADS (`no_ads`) | msg_premium_ads | PremiumPreviewNoAds → No Ads | …Description → No more ads in public channels where Telegram sometimes shows ads. | 5672-5673 |
| 7 | REACTIONS (`infinite_reactions`) | msg_premium_reactions | PremiumPreviewReactions2 → Infinite Reactions | PremiumPreviewReactions2Description → React with thousands of emoji — with multiple reactions per message. | 5897, 5896 |
| 8 | STICKERS (`premium_stickers`) | msg_premium_stickers | PremiumPreviewStickers → Premium Stickers | …Description → Exclusive enlarged stickers featuring additional effects, updated monthly. | 5679-5680 |
| 9 | ANIMATED_EMOJI (`animated_emoji`) | msg_premium_emoji | PremiumPreviewEmoji → Animated Emoji | …Description → Include animated emoji from different emoji sets in any message you send. | 5681-5682 |
| 10 | ADVANCED_CHAT_MANAGEMENT (`advanced_chat_management`) | menu_premium_tools | PremiumPreviewAdvancedChatManagement → Advanced Chat Management | …Description → Tools to set the default folder, auto-archive and hide new chats from non-contacts. | 5787, 5839 |
| 11 | PROFILE_BADGE (`profile_badge`) | msg_premium_badge | PremiumPreviewProfileBadge → Profile Badge | …Description → A badge next to your name showing that you are helping support Telegram. | 5683-5684 |
| 12 | MESSAGE_PRIVACY (`message_privacy`) | filled_messages_paid | PremiumPreviewPaidMessages → Paid Messages | …Description → Charge a fee for messages from non-contacts or new senders. | 5685-5686 |
| 13 | ANIMATED_AVATARS (`animated_userpics`) | msg_premium_avatar | PremiumPreviewAnimatedProfiles → Animated Profile Pictures | …Description → Video avatars animated in chat lists and chats to allow for additional self-expression. | 5687-5688 |
| 14 | SAVED_TAGS (`saved_tags`) | premium_tags | PremiumPreviewTags2 → Tags in Saved Messages | PremiumPreviewTagsDescription2 → Organize your Saved Messages with tags for quicker access. | 5676-5677 |
| 15 | APPLICATION_ICONS (`app_icons`) | msg_premium_icons | PremiumPreviewAppIcon → Premium App Icon | …Description → Choose from a selection of Telegram app icons for your homescreen. | 5814-5815 |
| 16 | EMOJI_STATUS (`emoji_status`) | premium_status | PremiumPreviewEmojiStatus → Emoji Status | …Description → Add any of thousands emojis next to your name to display current activity. | 5898-5899 |
| 17 | TRANSLATIONS (`translations`) | msg_premium_translate | PremiumPreviewTranslations → Real-Time Translation | …Description → Real-time translation of channels and chats into other languages. | 5900-5901 |
| 18 | WALLPAPER (`wallpapers`) | premium_wallpaper | PremiumPreviewWallpaper → Wallpaper for Both Sides | …Description → Set custom wallpapers for you and your chat partner. | 5906-5907 |
| 19 | NAME_COLOR (`peer_colors`) | premium_colors | PremiumPreviewProfileColor → Name and Profile Colors | …Description → Choose a color and logo for your profile and replies to your messages. | 5908-5909 |
| 20 | LAST_SEEN (`last_seen`) | menu_premium_seen | PremiumPreviewLastSeen → Last Seen Times | …Description → View the last seen and read times of others even if you hide yours. | 7807-7808 |
| 21 | BUSINESS (`business`) | filled_premium_business | TelegramBusiness → Telegram Business | PremiumPreviewBusinessDescription → Upgrade your account with business features such as location, opening hours and quick replies. | 7811, 7817 |
| 22 | MESSAGE_EFFECTS (`effects`) | menu_premium_effects | PremiumPreviewEffects → Message Effects | …Description → Add over 500 animated effects to private messages. | 5902-5903 |
| 23 | TODO (`todo`) | msg_premium_icons | PremiumPreviewTodo → Checklists | …Description → Plan, assign, and complete tasks –\nseamlessly and efficiently. | 5904-5905 |
| 24 | SHARING_DISABLE (`pm_noforwards`) | filled_sharing_off2_24 | PremiumPreviewSharingDisable → Disable Sharing | …Description → Disable screenshots, saving and forwarding messages in private chats. | 5916-5917 |
| 25 | AI_EDITOR (`ai_compose`) | premium_ai_editor | PremiumPreviewAIEditor → AI Tools | …Description → Transform your messages and entire chats in your preferred style and language. | 5918-5919 |
| 26 | RICH_EDITOR (`rich_formatting`) | premium_rich_editor | PremiumPreviewRichEditor → Rich Formatting | …Description → Add headers, tables, lists, AI and inline media to messages. | 5920-5921 |

Line refs for each `premiumFeatures.add`: #1 `:993-994`, #2 `:995`, … #26 `:1019` (one line each, in table order).
Tapping a row → `PremiumFeatureBottomSheet(type)` (`:914`), see B.4.

### Subscribe button (bottom, sticky) — `:919-943, 1300-1408, 2130-2170`
* Container: height **64** (48 + 8 + 8), side margins 4, padding 8 (`:926, 933`), glass/blur background radius 28 with 40dp fade above (`:928-937`), press-scale 0.02 (`:932`). Hidden for premium users unless upgrading to a longer tier (`:1459`).
* `PremiumButtonView` (`Components/Premium/PremiumButtonView.java`): corner radius **8** (default, `:69`), fill = main premium gradient `premiumGradient1..4` = **#55A5FF → #A767FF → #DB5C9D → #F38926**, stops 0/0.5/0.78/1, direction (0,1)→(1.5,0) (`PremiumGradient.java:29, 169, 257-258`), drifting by `−width×0.1×progress` with progress ping-pong 1↔3 (`PremiumButtonView.java:274-287`); shimmer sweep (`CellFlickerDrawable`, speed 1.2, repeatProgress 4) (`:76-79, 298-301`); text **white, 14 bold**, animated text change 350 ms EASE_OUT_QUINT (`:108-113`); loading state = circular spinner sliding in from below 24dp, 320 ms (`:87-106, 251`).
* Text (`getPremiumButtonText`, `:1300-1408`):
  * `SubscribeToPremium` "Subscribe for %s per month" (`strings:5689`) — monthly, or annual when server flag `show_annual_per_month` is on (`msg/MessagesController.java:4482`).
  * `SubscribeToPremiumPerYear` "Subscribe for %s per year" (`strings:5690`) — annual tier otherwise.
  * `SubscribeToPremiumPerCustom` "Subscribe for %1$s / %2$s" (multi-year) (`strings:5691`).
  * `UpgradePremiumPerYear` "Upgrade for %s per year" / `UpgradePremiumPerMonth` (sic, same English) for upgrades (`strings:5692-5693`).
  * `SubscribeToPremiumNoPrice` "Subscribe" / `Loading` when prices unknown (`strings:5694`).

## B.3 Premium badge / emoji status next to names
* If a user/channel has an `emoji_status` → its custom emoji (server document, animated) replaces the badge (`ui/Cells/DialogCell.java:3410-3436`); collectible statuses get particles (`:3416`).
* Otherwise premium users show `msg_premium_liststar` (bundled small star) tinted with `chats_verifiedBackground` **#33A8E6** via MULTIPLY (`Components/Premium/PremiumGradient.java:55, 90-94`; `TC:261`).
* Menu/feature stars use `msg_settings_premium` / `msg_premium_normal` masked with the main premium gradient (`PremiumGradient.java:56-58, 67-69`).
* Emoji status picker opens from the "Emoji Status" feature row for premium users (`PremiumPreviewFragment.java:2530`).

## B.4 Feature detail sheet — `ui/Components/Premium/PremiumFeatureBottomSheet.java`
* Top area painted with the premium background gradient, rounded **24** (`:181-192`); close button 24 in a 52×52 frame at top-right, top 24, white α40/α100 pressed, r=12 (`:198-202, 313`).
* ViewPager of pages (height = page height + offset, `:205-215`, at top 18 `:311`); each page = phone-frame video preview (`VideoScreenPreview`) whose video is the **server** document `premiumPromo.videos[i]` matched by `premiumPromo.video_sections[i]` == feature key (`VideoScreenPreview.java:227-238`) + title **20** (margins 21/20/21) + description **15** (`PremiumFeatureBottomSheet.java:695-702`).
* Pages for LIMITS / STORIES / BUSINESS / GIFTS use list pages with action-bar titles `DoubledLimits` "Doubled Limits", `UpgradedStories` "Upgraded Stories", `TelegramBusiness` (`:329-338, 636-645`; `strings:5781, 6892, 7811`).
* Button: PremiumButtonView 48 tall, margins 16 (`:449`); text = subscribe text, or `AboutTelegramPremium` "About Telegram Premium" (`:569-578`, `strings:5817`), or `UnlockPremiumReactions` "Unlock Premium Reactions" (`strings:5644`); premium users see overlay "OK"/"Understood" (`:454-456`).

## B.5 Name / profile colour — `ui/PeerColorActivity.java`

Entry: `ChangeUserNameColor` "Change Your Color" row (`ChangeNameColorCell`, `:2298-2330`, `strings:2420`).

### Structure
* Action bar: segmented tabs (`FilledTabsView`, height 40) **`UserColorTabProfile` "Profile" | `UserColorTabName` "Name"** (`:1707-1719`, `strings:7530, 7529`). Channels: single title `ChannelColorTitle2` 20 bold (`:1721-1728`).
* Horizontal pager of 2 `Page`s (`PAGE_PROFILE`, `PAGE_NAME`) (`:1700`).
* Each page: preview pinned at top + `RecyclerView` (GridLayoutManager span 3, side insets 10, list item animator 350 ms EASE_OUT_QUINT) (`:330-354, 758-763`).
* Bottom sticky button, same container spec as Premium (64 tall, margin 4, padding 8, glass r=28) (`:1786-1806`), `ButtonWithCounterView`, text **`UserColorApply` "Apply Style"** (`strings:7509`) with a lock glyph prefix for non-premium (`:750-756, 1255`); "Wear Collectible" for gift colours (`strings:7510`).

### Page rows — `updateRows()` `:1148-1230`
| # | Row | Content |
|---|---|---|
| 0 | colorPickerRow | `PeerColorGrid` (below) |
| 1 | iconRow | `SetReplyIconCell`: `UserReplyIcon` "Add Icons to Replies" (Name) / `UserProfileIcon` "Add Icons to Profile" (Profile), text 16, side 20; right side shows chosen emoji 24dp at 21 from edge or `UserReplyIconOff` "Off" (`:928-1000`; `strings:7511, 7512, 7515`). Tap → `SelectAnimatedEmojiDialog` TYPE_SET_REPLY_ICON (Name, emoji 24) / TYPE_SET_REPLY_ICON_BOTTOM (Profile, 16) (`:1036-1062`). |
| 2 | infoRow | Name: `UserColorHint` "You can choose a color to tint your name, the links you send, and replies to your messages." / Profile: `UserProfileHint2` "You can also change color of your name and customize replies to you. **Change >**" (`:464-471`; `strings:7503, 7514`) |
| (3) | clearRow (Profile, when a colour set) | `UserProfileColorReset` "Reset Profile Color" (`:488`, `strings:7584`) |
| … | gifts tabs + collectible gift grid (3 columns), loading 9 shimmer cells (`:1171-1223`) | Star-gift collectibles (server) |
| last | buttonRow | spacer for the bottom button |

### Name preview (Name tab) — `:775-796`, `ui/Cells/ThemePreviewMessagesCell.java:105-145`
Card margins 12, corner radius **16**, sits over the chat wallpaper with fades (72 top, 16 bottom). Contains one incoming message from "you":
* text `UserColorPreview` "Your name and replies to your messages will be shown in the selected color." (`strings:7504`),
* quoting a reply `UserColorPreviewReply` "Reply to your message" (`strings:7505`),
* with a link preview: site `AppName`, title `UserColorPreviewLinkTitle` "Link Preview", description `UserColorPreviewLinkDescription` "Your selected color will also tint the link preview." (`strings:7506-7507`).
The reply quote bar + name + link preview recolour live; selected reply emoji is drawn as a repeating pattern in the quote.

### Profile preview (Profile tab) — `ProfilePreview`, `:3290-3640`
Coloured header (profile colour gradient, avatar colour override from the Name page), avatar **86** round at 82 from bottom (`:3610-3614`), forum r=18 else 54 (`:3626`); name 20 at bottom margin 40.33, subtitle ("online") 14 at 20.66 (`:3337-3346`); emoji status 24 next to name (`:3333, 3379`); background-emoji pattern around the avatar (`StarGiftPatterns.drawProfileAnimatedPattern`, `:3616`).

### Colour grid — `PeerColorGrid`, `:2570-2940`
* Colours come from the **server**: `help.getPeerColors` (Name) / `help.getPeerProfileColors` (Profile) (`msg/MessagesController.java:24283, 24300`), with appConfig fallback `peer_colors`/`dark_peer_colors`/`peer_colors_available` (`:5206-5274`). Each `PeerColor` has up to 3 colours (light and dark sets); hidden colours skipped (`:5175-5179`). Order = server order.
* Columns: **7 on Name**, **8 on Profile** (`:2803-2809`).
* `iconSize = min(54dp, width / (cols + (cols+1)·0.28947))`; horizontal gap `min(iconSize·0.28947, 8dp)`; vertical gap `min(iconSize·0.315789, 11.33dp)`; height = rows·iconSize + (rows+1)·vGap; grid centred (`:2811-2816, 2834-2836`).
* Swatch drawing (`:2654-2726`): circle filled with colour1; if colour2 → lower-right triangle (diagonal from top-right to bottom-left) in colour2; if colour3 → centred square **31.5 %** of the diameter, rotated 45°, corner r 2.33, in colour3. Selected: ring stroke 2 in `windowBackgroundWhite` inset (`:2689-2697`); press bounce scale 0.05. "No colour"/reset swatch draws a white × (stroke 2, half-size 5→4 when selected) or a white lock when locked (`:2700-2724`).
* The 7 built-in name colours (ids 0-6, `isDefaultName`, `MessagesController.java:5175`) map to `avatar_nameInMessage` Red **#CC5049**, Orange **#D67722**, Violet **#955CDB**, Green **#40A920**, Cyan **#309EBA**, Blue **#368AD1**, Pink **#C7508B** (`TC:184-190`; order `Theme.java:2746`). A user with no colour set gets `id % 7` (`PeerColorActivity.java:1963`).

### Saving
* Non-premium tap on Apply → `PremiumFeatureBottomSheet(PREMIUM_FEATURE_NAME_COLOR)` (`:1885-1888`).
* Name: `account.updateColor{color, background_emoji_id}` (`:1971-1995`); Profile: same with `for_profile=true` (`:2007-2008`). Toasts `UserColorApplied` "Your name color has been updated!" / `UserProfileColorApplied` "Your profile color has been updated!" (`strings:7553, 7557`).
* Leaving with changes (premium) → dialog `UserColorUnsaved` "Unsaved Changes" / `UserColorUnsavedMessage` "You have changed your color or icon settings. Apply changes?", buttons Dismiss / Apply (`:1845-1872`; `strings:7548-7549`).

## B.6 What is server-backed
| Item | Source | ref |
|---|---|---|
| Feature list visibility + order | appConfig `premium_promo_order` (and `business_promo_order`) | `MessagesController.java:2900-2912`, `PremiumPreviewFragment.java:1021-1029` |
| Doubled-limits numbers | appConfig limits (`channelsLimitPremium`, …) | `PremiumPreviewFragment.java:993-994` |
| Plans, status text, promo videos | `help.getPremiumPromo` (`period_options`, `status_text`, `videos`, `video_sections`) | `MediaDataController.java:678`, `PremiumPreviewFragment.java:1988`, `VideoScreenPreview.java:227-238` |
| Prices | Google Play Billing product details (or invoice billing) | `PremiumPreviewFragment.java:1345-1370, 2026-2054` |
| Whether Premium UI is shown at all | `premiumFeaturesBlocked()`, `premium_purchase_blocked` | `SettingsActivity.java:815, 831`, `MessagesController.java:2826` |
| Annual-per-month display | `show_annual_per_month` | `MessagesController.java:4482` |
| Name/profile colours | `help.getPeerColors` / `getPeerProfileColors` (+ appConfig fallback) | `MessagesController.java:24283, 24300, 5206` |
| Reply/profile emoji, emoji statuses | server emoji sets (`SelectAnimatedEmojiDialog`) | `PeerColorActivity.java:1062` |
| Wallpaper for both sides | `messages.setChatWallPaper(for_both)` | `ChatThemeController.java:714-722` |
| Save colours | `account.updateColor` | `PeerColorActivity.java:1971, 2007` |
| Client-only/bundled | gradients & colours (ThemeColors), feature titles/descriptions/icons, 3D star model + `flecks.png`, particles | `TC:846-865`, `Icon3D.java:100, 254` |

## B.7 Premium colour tokens
| Key | Light default (`TC`) | Night (`night.attheme`) |
|---|---|---|
| premiumGradient0..4 | #4ACD43, #55A5FF, #A767FF, #DB5C9D, #F38926 (`:846-850`) | not overridden |
| premiumGradientBackground1..4 | #55A5FF, #A767FF, #DB5C9D, #F38926 (`:852-855`) | #03080F, #020207, #000000, #000000 (`:287-290`) |
| premiumGradientBackgroundOverlay | #FFFFFF (`:856`) | — |
| premiumStarGradient1/2 | #FFFFFF / #E3ECFA (`:857-858`) | #DC40EA / #6784FF (`:291-292`) |
| premiumStartSmallStarsColor | white α90 (`:861`) | #8180FF (`:379`) |
| premiumGradientBottomSheet1..3 | #5B9DE7, #AB87DD, #E794BE (`:863-865`) | — |

## B.8 Art provenance (replace, do not copy)
* 3D star / coin: `assets/models/*.binobj` + `assets/flecks.png` (bundled, OpenGL). Replace with our own static/animated star (e.g. Compose Canvas or our own Lottie).
* Feature icons `msg_premium_*`, `premium_*`, `menu_premium_*`, `filled_*`, `msg_premium_liststar`, `settings_premium` — bundled vector drawables (Telegram art). Use Material Symbols equivalents.
* `res/raw/premium_object_*.svg`, `star_*.json`, `premium_gift.json` — bundled SVG/Lottie used in other premium pages; do not copy.
* Feature preview videos — **server** documents from `help.getPremiumPromo`.

---

## Top 12 facts — Wallpaper

1. A 3- or 4-colour wallpaper is a "freeform" gradient drawn on a tiny 60×80 bitmap and scaled up. Each colour is weighted by `max(0, 0.9 − dist)^4`, after a swirl of `theta = (0.35·d)²·6.4` (`jni/image.cpp:1162-1200`, `MotionBackgroundDrawable.java:111-112`).
2. There are 8 anchor points: (.80,.10) (.60,.20) (.35,.25) (.25,.60) (.20,.90) (.40,.80) (.65,.75) (.75,.40), with y flipped. Colour i sits at anchor `(phase + 2i) mod 8` (`jni/image.cpp:1075-1122`).
3. Every outgoing message moves the gradient one phase back (`phase−1`, wrapping) over 500 ms, eased with cubic-bezier(0.33, 0, 0, 1). The outgoing-bubble gradient moves with it (`MotionBackgroundDrawable.java:60, 262-278, 745`; `ChatActivity.java:26148-26169, 26425`).
4. The default day wallpaper uses #DBDDBB, #6BA587, #D5D88D, #88B884 with the bundled `default_pattern.svg` in black at intensity 34. On Android 10+ the pattern is drawn with SOFT_LIGHT (`Theme.java:9832-9840`).
5. The default night theme is "Dark Blue". Its home accent uses #0E141A, #172431, #0F171E, #141C2B with the server pattern `fqv01SQemVIBAAAApND8LDRUhRU` at intensity +38. The AMOLED "Night" theme uses #6C7FA6, #2E344B, #7874A7, #333258 at intensity −0.57 (`Theme.java:4012-4024, 1806-1817`).
6. A negative intensity means a black background with the gradient showing only through the pattern mask (DST_IN). Light themes treat it as positive and hide such server wallpapers (`MotionBackgroundDrawable.java:453-578`; `Theme.java:4721`; `WallpapersListActivity.java:1020`).
7. Pattern colour on gradients is black on light and white on dark (average brightness < 0.3). On solid colours it comes from an HSB formula (brightness × 0.65 or 1 − b × 0.65) with alpha 0x66 (`MotionBackgroundDrawable.java:189-215`; `AndroidUtilities.java:5016-5027`).
8. The list screen rows are "Select from gallery", "Set a color", a 3-column grid (5 in landscape), "Reset Chat Backgrounds" and an info line. Tiles are 180 tall (square on the colour screen), with 12 outer padding, 3 gap and radius 16 on the outer corners (`WallpapersListActivity.java:1342-1379`; `WallpaperCell.java:377-412`).
9. The "Set a color" screen has 36 presets per mode: 9 four-colour gradients, 26 solid colours and black, with separate light and dark tables (`WallpapersListActivity.java:153-228`).
10. Preview chips are "Blurred" and "Motion" for photos, or "Colors", "Pattern" and "Motion" for colours. Blur downsizes to 450 px with stack-blur radius 12. Motion is an accelerometer parallax of ±16dp with scale (w+32)/w (`ThemePreviewActivity.java:1580-1585`; `Utilities.java:131-146`; `WallpaperParallaxEffect.java:54-107`).
11. The colour picker allows up to 4 colours. Patterns are a 100-tall horizontal list from the server. The intensity slider starts at 0.5 and becomes two-sided (−1…1) only for multi-colour wallpapers in dark themes (`ThemePreviewActivity.java:308, 2010-2069, 4088, 4416-4470`).
12. A per-chat wallpaper is set with `messages.setChatWallPaper`. "Apply for Me and %s" (`for_both`) needs Premium. In dark mode a photo wallpaper is dimmed by `intensity/100`, with the preview slider going from 0 to 0.90 (`ChatThemeController.java:714-760`; `ThemePreviewActivity.java:1464-1479, 1533, 2474`; `ChatBackgroundDrawable.java:97-99`).

## Top 12 facts — Premium

1. Settings row: the "Telegram Premium" icon tile has a gradient from #B659FF to #617CFF. The row is hidden when `premiumFeaturesBlocked()` (`SettingsActivity.java:815-817`).
2. The screen background is an animated 4-stop gradient: #55A5FF, #A767FF, #DB5C9D, #F38926 at stops 0, .5, .78, 1, running from bottom-left toward top-right. It drifts by −0.1·width·p, with p swinging between 1 and 3 (`TC:852-855`; `PremiumGradient.java:169, 257`; `PremiumPreviewFragment.java:657-668`).
3. Header: a 190dp interactive 3D star (bundled OpenGL model and `flecks.png`) over 200/100/50 star particles, depending on device class. Below it, the title "Telegram Premium" (22 bold, white) and a 14sp subtitle (`PremiumPreviewFragment.java:1760-1799`; `StarParticlesView.java:69-75`).
4. The plan picker is a rounded-16 card of 58dp rows: radio 28, title 16 (Annual/Semiannual/Monthly), a gradient discount badge "-N%", and "%s/month" on the right. Annual is selected by default (`PremiumTierCell.java:41-106, 218-285`; `PremiumPreviewFragment.java:2056-2068`).
5. Feature row: 28dp icon tile (r=10) at (18,12), title 15 bold, description 14 gray, text inset L62/R48/T8/B9, chevron 24 at right 18, divider from 62 (`PremiumFeatureCell.java:48-79, 143`).
6. Icon tile colours are sampled from one vertical gradient across the whole list: #F38926 (0), #DB5C9D (.32), #A767FF (.5), #55A5FF (.7), #4ACD43 (1). Rows go orange, pink, purple, blue, then green (`PremiumPreviewFragment.java:530-543, 1561-1568`).
7. Default order of the 26 rows: Doubled limits, Upgraded Stories, 4Gb Upload, Faster Download, Voice-to-Text, No Ads, Infinite Reactions, Premium Stickers, Animated Emoji, Advanced Chat Management, Profile Badge, Paid Messages, Animated Profile Pictures, Tags in Saved Messages, App Icon, Emoji Status, Translation, Wallpaper for Both Sides, Name and Profile Colors, Last Seen, Business, Message Effects, Checklists, Disable Sharing, AI Tools, Rich Formatting (`PremiumPreviewFragment.java:993-1019`).
8. The server decides which rows show and in what order (appConfig `premium_promo_order`; missing keys are dropped). Plans, status text and preview videos come from `help.getPremiumPromo`; prices come from Play Billing (`MessagesController.java:2900`; `PremiumPreviewFragment.java:1021-1029, 1988`).
9. Subscribe button: 48dp, radius 8, using the drifting main gradient (#55A5FF→#A767FF→#DB5C9D→#F38926) plus a shimmer, with white 14 bold text. It sits in a 64dp glass container (r=28). The text is "Subscribe for %s per month" or "…per year" (`PremiumButtonView.java:69-113, 274-301`; `PremiumPreviewFragment.java:919-937`; `strings:5689-5690`).
10. Badge: a premium user without an emoji status gets the small `msg_premium_liststar` tinted #33A8E6 next to their name. If they have an emoji status, the (server) custom emoji replaces it (`PremiumGradient.java:55, 90-94`; `DialogCell.java:3410-3436`).
11. PeerColorActivity has "Profile | Name" tabs. Name shows a live message preview (with reply and link preview) and a 7-column colour grid; Profile shows a profile header preview (avatar 86) and an 8-column grid. Swatches are a circle, a colour2 triangle, and a colour3 diamond at 31.5% size. Colours come from `help.getPeerColors` / `help.getPeerProfileColors` (`PeerColorActivity.java:1707-1719, 2654-2836`; `MessagesController.java:24283, 24300`).
12. "Apply Style" shows a lock for non-premium users and opens the Name-and-Profile-Colors premium sheet. Premium users save with `account.updateColor` (`for_profile` on the Profile tab). There are 7 built-in name colours (#CC5049, #D67722, #955CDB, #40A920, #309EBA, #368AD1, #C7508B); the default is `id % 7` (`PeerColorActivity.java:1885, 1963-2008`; `TC:184-190`).
