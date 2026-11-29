# Quote & Reply rendering spec (Telegram Android reference)

Source: Telegram Android (GPL), read-only reference clone at
`scratchpad/ref/tg`. Paths below are relative to `TMessagesProj/src/main/`.
All dimensions are dp unless stated. `dp(x)` in the source is `ceil(density * x)` px
(`java/org/telegram/messenger/AndroidUtilities.java:2810-2815`); `dpf2(x)` is the
unrounded `density * x` (`AndroidUtilities.java:2849-2853`).
`Theme.multAlpha(c, f)` sets alpha to `(int)(alpha(c) * f)` clamped to 0..255
(`java/org/telegram/ui/ActionBar/Theme.java:1208-1211`); so 0.10 -> 0x19, 0.12 -> 0x1E.

Abbreviations: `CMC` = `java/org/telegram/ui/Cells/ChatMessageCell.java`,
`RML` = `java/org/telegram/ui/Components/ReplyMessageLine.java`,
`QS` = `java/org/telegram/ui/Components/QuoteSpan.java`,
`MO` = `java/org/telegram/messenger/MessageObject.java`,
`TH` = `java/org/telegram/ui/ActionBar/Theme.java`,
`TC` = `java/org/telegram/ui/ActionBar/ThemeColors.java`,
`MC` = `java/org/telegram/messenger/MessagesController.java`.

## 0. Global inputs

| Input | Default | Ref |
|---|---|---|
| `SharedConfig.fontSize` (message text size) | 16 (18 on non-fold tablets) | `java/org/telegram/messenger/SharedConfig.java:321,615` |
| `SharedConfig.bubbleRadius` | 17 | `SharedConfig.java:323,617` |
| `smallerDp = (2*fontSize + 10) / 3` | 14 at fontSize 16 | `TH:8136` |
| `chat_msgTextPaint` size | `fontSize` = 16 | `TH:8133` |
| `chat_replyNamePaint` size / weight | `smallerDp` = 14, **bold** (`AndroidUtilities.bold()`) | `TH:8104-8105, 8138` |
| `chat_replyTextPaint` size | `smallerDp` = 14, regular | `TH:8106, 8139` |
| `chat_quoteTextPaint` size | `smallerDp - 1` = 13 (only for quote-replies on sticker/round messages) | `TH:8107, 8140`; `CMC:16408` |
| `chat_forwardNamePaint` size | `smallerDp` = 14 | `TH:8145` |
| `getExtraTextX()` | 2 when bubbleRadius >= 15, 1 when >= 11, else 0 | `CMC:12220-12231` |

Everything below is given for fontSize 16 / bubbleRadius 17 and the formula.

---

## 1. Reply preview inside a bubble

### 1.1 When it is shown
* Shown when the message has a valid reply target, or a story reply, or `reply_to.quote_text`, or `reply_to.reply_from` (reply to another chat) (`CMC:16374`).
* A reply whose target is **deleted** (`TL_messageEmpty`), history-clear, or topic-create is *not valid* (`MO:4014-4019`), so **no panel is drawn at all** unless the reply carries `quote_text` or `reply_from` (then it is drawn from that data).
* "Loading..." placeholder (name = `R.string.Loading` "Loading...", no text) is only drawn in the reply-bot dialog / filtered view (`CMC:16866-16888`, `ChatActivity.java:43157-43159`). Name also falls back to "Loading..." when no sender name can be resolved (`CMC:16582-16584`).
* Story reply whose story expired: text = expired-story string, no thumbnail (`CMC:16411-16418`).

### 1.2 Vertical space reserved (namesOffset)
* `namesOffset += 20 + replyTextSize + replyNameSize` = 20 + 14 + 14 = **48** (`CMC:16377`); +5 for non-text message types (`CMC:16380-16381`); +12 for emoji-only messages without forward header (`CMC:16378-16379`).
* Multi-line quote replies add `max(0, replyTextHeight - 3.66 - 14)` (`CMC:16833-16835`).

### 1.3 Geometry (`replyHeight`, start point, rect)
* `replyHeight = 9 + nameSize + max(replyTextLayoutHeight - 3.66, textSize)` (`CMC:17448`). One line of 14sp Roboto is ~16.4 tall, so single-line `replyHeight = 9 + 14 + 14 = 37`.
* `replyStartX` (normal bubble): outgoing `bgLeft + 12 + extraX`; incoming `bgLeft + (drawPinnedBottom ? 12 : 18) + extraX` (the +6 is the tail side); media bubbles `bgLeft + 12 + extraX` (`CMC:17466-17477`). Emoji-only: `-7` (`CMC:17479-17480`).
* `replyStartY = 12 + (senderName ? nameHeight + 1 : 0) + (forwardHeader ? 4 + forwardHeight : 0)` then `+0.66` (`CMC:17483-17485`); `forwardHeight = 4 + 2*14 = 32` (`CMC:17482`).
* **Panel rect (`replySelectorRect`)**, normal bubble (`CMC:20047-20052`):
  * left = `bgLeft + 10 + (incoming && !media && !drawPinnedBottom ? 6 : 0) + extraX` = `replyStartX - 2`
  * right = `bgRight - (10 + (outgoing && !media && !drawPinnedBottom ? 6 : 0)) - extraX` (`CMC:20043`) i.e. **the panel always spans the full bubble content width** (12 dp inside the bubble body on both sides at default radius), not the text width.
  * top = `replyStartY - (!media && drawPinnedTop && !senderName ? 2 : 0) - (forwardHeader && !senderName ? 2px : 0)`
  * bottom = `replyStartY + replyHeight + 4` -> single-line panel is **~41 dp** tall.
* Sticker / round / emoji messages (`shouldDrawWithoutBackground`, `MO:11492-11494`): rect = `(replyStartX-7, replyStartY-3, replyStartX + max(nameW,textW) - 4, replyStartY + replyHeight + 3)` (`CMC:19998-20007`) on a service-colour (`paint_chatActionBackground`) round rect radius **4** (`CMC:19938-19943`); line/name/text all white (`RML:449-454`, `CMC:19919-19930`).

### 1.4 Corner radii of the background (`RML:653-659`, `CMC:19996-20016, 20068`)
* `bottomRad = min(4, bubbleRadius) = 4`; `leftRad = bottomRad`.
* `rightRad`: 4 if a sender name / forward header / topic is drawn above; else `bubbleRadius * 0.6 = 10.2` (incoming, or outgoing not pinned-top), or `bubbleRadius / 3 = 5.67` (outgoing pinned-top) (`CMC:20009-20015`). This makes the top-right corner follow the bubble corner when the reply is the first element.
* Resolved radii: top-left & bottom-left = `max(dp(floor(bubbleRadius/3)), dp(4))` = **5**; top-right = `rightRad`; bottom-right = **4** (`RML:654-657`).

### 1.5 Background colour
`backgroundColor` (`RML:259-497`), drawn by `drawBackground` (`RML:689-700`):

| Case | Background | Ref |
|---|---|---|
| Incoming, known sender | `multAlpha(nameColor1, 0.10)` (same alpha day and night) | `RML:439-441` |
| Incoming, unknown sender (`reply_from.from_name`, hidden) | `multAlpha(chat_inReplyLine, 0.10)`, name = `chat_inReplyNameText` | `RML:442-448` |
| Outgoing | `multAlpha(lineColor, dark ? 0.12 : 0.10)` where lineColor = `chat_outReplyLine` (or `chat_outReplyLine2` for multi-colour peers) | `RML:455-471` |
| Sticker/round | transparent (service bubble instead) | `RML:449-454` |

Press ripple: `replyLine.getColor()` with alpha 0x1E (11.8%) (`CMC:19918`). While a reply jump is loading, a shimmering `LoadingDrawable` with colours color1 @10/30/30/125% and a 1 dp stroke is drawn over it (`RML:768-802`).

### 1.6 Left vertical line (`RML:574-647`)
* `rad = floor(bubbleRadius / 3) = 5` (8 for sponsored). The shape is a round-rect from `rect.left` to `rect.left + max(3, 2*rad) = rect.left + 10`, full panel height, corner radius `rad = 5`, then **clipped to the leftmost 3 dp** (`RML:576-577, 617-620`). Result: a **3 dp wide bar whose top-left/bottom-left follow the 5 dp panel corner** (it is flush with the panel's left edge; no gap).
* Single colour: `color1` (`RML:615-621`).
* Multi-colour (premium/peer colour with 2 or 3 colours): a 3 dp wide bitmap tile repeated vertically (`RML:622-646, 807-840`), generated natively (`jni/image.cpp:2475-2522`):
  * bar height `round(6.33 dp)`; period 2-colour = `dp(6.33+3+3.33) = dp(12.66)`, 3-colour = `dp(6.33+6.33+3+3.33) = dp(19)` (`RML:812-817`).
  * Within one period (top->bottom): `[0, period - bars)` = color1 ("gap", ~6.33), then a 6.33 bar of color2, then (3-colour) a 6.33 bar of color3 (`image.cpp:2461-2468, 2480-2483`).
  * **45° skew**: pixel (x, y) takes colour `ref[(y + x) mod period]` -> stripes run diagonally "/" ; a 1-pixel averaged colour softens each boundary (`image.cpp:2485-2521`).
  * Tile used height is truncated to a whole number of periods (`RML:628-633`); a vertical scroll offset animates only while loading / on colour switch (`RML:635-638`).
  * Colour order: when a 3rd colour exists the 2nd and 3rd server colours are swapped, so bar2 = server[2], bar3 = server[1] (`RML:164-173`).
  * Outgoing multi-colour (`reversedOut`): all colours = `chat_outReplyLine2`; 2-colour: gap = 35% alpha, bars 100%; 3-colour: gap = 20%, bar2 = 50% over 20% (~60%), bar3 = 100% (`RML:455-469, 808-811`). In that case `getColor()` (name, quote icon, ripple) returns color2 (`RML:114-116`).

### 1.7 Name (`replyNameLayout`)
* Paint `chat_replyNamePaint`: 14, bold, single line, ellipsized END to `maxWidth` (`CMC:16751, 16763`).
* Colour = `replyLine.check(...)` = nameColor (`CMC:19916`): incoming = peer colour color1 (`RML:439-441`), unknown -> `chat_inReplyNameText` (`RML:447`), outgoing = `chat_outReplyNameText` (`RML:471`), stickers = `chat_stickerReplyNameText` (`CMC:19924`).
* Position: x = `replyStartX - 1 + 10 (+ thumb + 3)` = **rect.left + 11** (no thumb); y (layout top) = `replyStartY + 3` = **rect.top + 3** (`CMC:19986, 20127-20128, 20146`). Sticker variant offsets: x -6, y +1 (`CMC:20127-20128`).
* Name text: user/chat name; for `reply_from`/quote replies `getReplyQuoteNameWithIcon()` prefixes a user/group/channel icon span when the target is in another chat (`MO:13039-13099`).
* Width: `maxWidth = getMaxNameWidth() - (out ? 20 : 10)` (-10 more for non-text / share button) (`CMC:16388-16396`); quote reply: name `maxWidth -= 24` to leave room for the quote icon (`CMC:16748-16750`).

### 1.8 Text (`replyTextLayout`)
* Paint `chat_replyTextPaint` 14 regular (`CMC:16408`).
* Normal reply: **1 line**: newlines replaced by spaces, first 150 chars, ellipsized END (`CMC:16670-16690`); quote/code spans stripped (`CMC:16678-16679`); monospace spans removed (`CMC:16786-16791`).
* Quote reply (`reply_to.quote == true`): text = `quote_text` with entities, newlines -> spaces (`CMC:16629-16638`), width `maxWidth + 36` (`CMC:16793-16796`), **max 5 lines** with END ellipsis (`CMC:16820-16823`). If the quote is ellipsized and the source chat is inaccessible, a tap reveals the full text (`replyTextRevealed`, `ChatActivity.java:42018-42021`).
* Position: x = `rect.left + 11` (+ thumb + 3 for normal replies), y top = `replyStartY + 3 - 1 + 14 + 5` = **rect.top + 21** (`CMC:20182-20195`). Quote reply with thumb: x -2 and the first line is indented by `thumbSz + 4` via `LeadingMarginSpan` so lines 2..5 run under the thumbnail (`CMC:16797-16802, 20184-20189`).
* Colour (`CMC:19953-19981`):
  * text/caption replies (and all quote replies): `chat_in/outReplyMessageText`.
  * media/service replies (photo, voice, poll, etc.): `chat_in/outReplyMedia­MessageText` blended **60%** toward `adaptHue(color, nameColor)` (hue of name colour, saturation lerped 25% toward it; `TH:1168-1178`).
  * on press, all blend toward the name hue (`blendPressed`).
  * Story replies: text = name colour.
* Spoilers in reply text use `chat_outTimeText` (outgoing) or text colour (`CMC:20150-20155`).
* Reply to a poll option / to-do item: a 12 dp check circle precedes the text, text shifted +16 (`CMC:16585-16629, 20190-20199`).

### 1.9 Thumbnail
* Shown for replies to photo/video/GIF/document-thumb/story; not for stickers, secret media, webpage docs (`CMC:16507-16525`).
* Size `min(rect.height - 10, (quote ? 3 : 7) + 14 + 14)` -> **31** for a single-line panel (35 cap; quote cap 31) (`CMC:20096`).
* Position: `rect.left + 8`, `rect.top + 5` (+2 for a 1-line quote reply) (`CMC:20097`).
* Corner radius **4**; round video -> radius 32 (circle) (`CMC:16511-16515`).
* Spoiler media: blurred thumb + white particle spoiler at 32.5% alpha (`CMC:20100-20124`).
* Text width shrinks by `(quote ? 3 : 7) + 14 + 14` (`CMC:16523`).

### 1.10 Quote icon on quote replies
* Drawable `R.drawable.mini_quote` (16x16 dp, a closing double quote "”" glyph ~9x7 dp centred in the box; xxhdpi asset 48x48 px) tinted SRC_IN with `replyLine.getColor()` (`CMC:16404-16407, 20130-20142`).
* Bounds: right = `rect.right - (drawPinnedTop ? 2 : 3)`, top = `rect.top + (drawPinnedTop ? 2 : 3)`, size = intrinsic 16x16 (`CMC:20135-20140`).
* Name width reserves `2 + 4 + (!pinnedTop ? 2 : 0) + 16` (`CMC:16769-16773`).

### 1.11 Background emoji pattern (premium `background_emoji_id`)
* Emoji id: `user.color.background_emoji_id` (`java/org/telegram/messenger/UserObject.java:218-221`) / chat equivalent; collectible colours use `background_emoji_id` and an optional gift sticker in slot 0 (`RML:205-230`).
* Drawable size base 20 dp, static cache, tinted with `emojiColor` = line colour (`RML:481-495, 734`).
* Clip to panel rect. Anchor `x0 = max(rect.right - 15, rect.centerX)` (`-12` if quote icon present), `y0 = min(rect.centerY, rect.top + 21)` (`RML:724-728`).
* Each item centre = `(x0 - dx, y0 + dy)`, half-size = `10 * scale` (so drawn size `20*scale`), alpha = `0.30 * a` (`RML:741-746`):

| # | dx | dy | scale | a | only with quote |
|---|---|---|---|---|---|
| 1 | 4 | -6.33 | 1.00 | 1.0 | |
| 2 | 30 | 3 | 0.78 | 0.9 | |
| 3 | 46 | -17 | 0.60 | 0.6 | |
| 4 | 69.66 | -0.666 | 0.87 | 0.7 | |
| 5 | 98 | -12.6 | 1.03 | 0.3 | |
| 6 | 51 | 24 | 1.00 | 0.5 | |
| 7 | 6.33 | 20 | 0.77 | 0.7 | |
| 8 | -19 | 12 | 0.80 | 0.6 | yes |
| 9 | -22 | 36 | 0.70 | 0.5 | yes |

(`RML:706-718`). Fades/scales in over 440 ms EASE_OUT_QUINT once loaded (`RML:109, 703`). All colour changes animate over 400 ms EASE_OUT_QUINT (`RML:102-108`).

### 1.12 Forwarded header ("Forwarded from")
* Two `StaticLayout`s with `chat_forwardNamePaint` (14): line 0 = `"Forwarded from"` (`R.string.ForwardedFrom`, regular), line 1 = `[avatar] Name` **bold** (bold unless only `from_name` is known) (`CMC:16309-16351, 17027-17037`).
* Avatar span size `1.23 * 14 = 17.2` dp, translated -0.33 (`CMC:16265-16267`), name ellipsized to `maxWidth - 17.33` (`CMC:16316`).
* Position: x = `bgLeft + 10 + extraX` (out) / `bgLeft + (media||pinnedBottom ? 10 : 16) + extraX` (in) (`CMC:19789, 19796`); y = `7 + (senderName ? nameH + 1 : 0)` +2 for text messages not pinned-top / media w/o name (`CMC:19747-19753`). Line 1 is `forwardHeight/2 + 1.33 = 17.33` below line 0 (`CMC:19838`).
* Space reserved: `8 + 2*14 = 36` (`CMC:16363`).
* Colour: outgoing `chat_outForwardedNameText`; incoming = **forwarded peer's name colour** (`keys_avatar_nameInMessage[colorId]` or peer colour[0]), default `chat_inForwardedNameText` when no peer (`CMC:19755-19784`). Both lines share the colour.
* No background except a ripple of `multAlpha(color, 0.15)` on press (`CMC:19826-19832`); stickers/round: service-colour round rect radius 6, padding 7/6 (`CMC:19697-19716`).

---

## 2. Block quote inside message text (`> ` / `messageEntityBlockquote`)

Messages do **not** use `QuoteSpan.Block.draw`; the text is cut into `TextLayoutBlock`s and the bubble draws quote blocks with `ReplyMessageLine` type `TYPE_QUOTE` (`CMC:14083-14155`). `QuoteSpan` only supplies the text styling.

### 2.1 Text inside the quote
* Entity -> `QuoteSpan.putQuote(...)` (`MO:8608-8609`), which adds `QuoteStyleSpan` + `QuoteSpan` (`QS:139-156`).
* **Text size = fontSize - 2 = 14** (vs 16 body), regular (`QS:110-121`). (Composer uses 16 + `textScaleX 1.1` measure only, `QS:114-120`.)
* Leading margin = **10** for messages (`adaptLineHeight = false`, `MO:9002`; `QS:95-97`). The line sits at x = 0 of the block, text starts 10 dp right of it.
* No extra line-height in messages (`chooseHeight` is a no-op when `adaptLineHeight` is false, `QS:124-136`).
* Text colour unchanged (`chat_messageTextIn/Out`). Links in quotes: incoming = quote line colour, outgoing = `chat_messageLinkOut` (`CMC:14124-14127`). Spoilers use the line colour (`CMC:14122`).
* Layout width = message max width - 24 (`MO:9206`); for bubble sizing each quote line counts +32 (`MO:9295, 9332-9335`).

### 2.2 Spacing above/below (`MO:9174-9181`)
* Quote is the whole message: padTop = padBottom = **6**.
* Otherwise: padTop = **8** if it is the first block, else **6**; padBottom = **7**.
(Code blocks / plain blocks between them have their own pads.)

### 2.3 Background + line (`CMC:14082-14098`)
* Width = `block.maxRight + 24`, but if that exceeds **70%** of the available width use the full width (`CMC:14082`). (`maxRight` includes the 10 dp margin.)
* Rect (block-local, text top = 0): top = `-padTop + (first ? 4.66 : 3)`, bottom = `blockHeight + 4`, left = 0 (`CMC:14089`). So for a stand-alone quote the tint starts ~1.3 dp above the first text line and ends 4 dp below the last line.
* Background: `drawBackground(rect, 5, 5, 5)` -> **all four corners radius 5** (`max(dp(floor(17/3)), dp(5))`) (`RML:653-659`).
* Line: identical to the reply line (3 dp wide, 5 dp-radius shape, dashed for multi-colour peers) (`CMC:14098`, `RML:574-647`).
* Colours (`RML:301-391, 455-471`): `TYPE_QUOTE` uses the **message author's** peer colour for incoming messages (user/channel/forward origin; colorId 5 fallback, `RML:310`); bg = `multAlpha(color1, 0.10)` (`RML:390`). Outgoing: line `chat_outReplyLine` (`chat_outReplyLine2` for multi-colour), bg `multAlpha(line, dark ? 0.12 : 0.10)`.
* Press/tap on collapsible quote: whole block scales with `ButtonBounce` 0.01 (`CMC:14092-14095`).

### 2.4 Quote icon
* `R.drawable.mini_quote`, 16x16, tinted with line colour (`quoteLine.getColor()`), top-right: right = `rect.right - (drawPinnedTop ? 2 : 3)`, top = `rect.top + (drawPinnedTop ? 2 : 3)` (`CMC:14099-14120`). Drawn for collapsed and expanded quotes. RTL blocks shift by `rtlOffset - 10` (`CMC:14072`).

### 2.5 Expandable (collapsed) quote (`entity.collapsed`)
* `collapsedHeight = min(16 * 1.4 * 3, height) = min(67.2, height)` (text size of the body paint, not the 14 dp quote size) - about 3.5 quote lines (`MO:9229, 9262`).
* Default state: collapsed (`MO:1037-1043`); height animates `lerp(height, collapsedHeight, t)` (`MO:1031-1036`).
* Bottom **24 dp fade-out** (DST_OUT linear gradient) on the text when collapsed (`CMC:14246-14252`; `java/org/telegram/ui/GradientClip.java:29-60`).
* Arrow: `R.drawable.arrow_more` tinted line colour, bounds 16x16 at right = `width - 7`, bottom = `blockHeight - 2`; rotated `lerp(180, 0, collapsed)` -> 0° collapsed, 180° expanded (`CMC:14129-14152`).
* Tap anywhere in the block toggles (`CMC:2556-2580`); state stored per message in `expandedQuotes`.
* Composer `QuoteSpan` uses `COLLAPSE_LINES = 3` and greys collapsed text: `blendOver(text @55%, quoteColor @40%)` (`QS:52, 263-274, 714-717`).

### 2.6 Composer variant (for reference only)
`EditTextCaption` draws `QuoteSpan.Block.draw`: bg `quoteColor` alpha 0x1E, right corners 4, left 0; line `-3..0` x, left corners 4; quote icon 4 dp from right, vertically centred (or top+4 when tall); colour `chat_inQuote` (`QS:369-418`, `java/org/telegram/ui/Components/EditTextCaption.java:96`). `chat_inQuote`/`chat_outQuote` are not used in bubbles.

---

## 3. Name (peer) colours

### 3.1 Colour id
`colorId = user.color.color` if set, else `user.id % 7` (`UserObject.java:212-216`); chats identical (`ChatObject.java:2578-2583`).

### 3.2 Base ids 0..6 (theme keys, `TH:2746`)
`keys_avatar_nameInMessage = {Red, Orange, Violet, Green, Cyan, Blue, Pink}` for ids 0..6.
For id < 7: line = name = `avatar_nameInMessage[id]`, single colour (`RML:151-155`; `MC:5287-5290`).

### 3.3 Ids >= 7 (premium / channel-boost colours)
* From server `help.getPeerColors`, cached in prefs (`MC:1754, 24292`, `MC:5159-5204`). Each `PeerColor` has 6 light + 6 dark colours (`MC:5277-5291`); the chat uses `colors[0..2]` (dark set in dark themes) (`RML:164-166`). Not present in source (values come from the server; per API docs ids 7-13 are 2-colour and 14-20 are 3-colour variants of the 7 base hues).
* Derivation: line color1 = c[0], dashes c[1] (and c[2]); name = c[0]; background = c[0] @ 10%; emoji tint = c[0] (`RML:164-173, 439-441, 495`).
* If the id is unknown: falls back to `chat_in/outReplyLine` (`RML:159-163`).
* Collectible (gift) colours `TL_peerColorCollectible`: colours[0..2] for line, `accent_color` for name, bg = accent @10%, gift sticker emoji (`RML:176-233`).

### 3.4 Dash pattern summary
2 colours: [6.33 c0][6.33 c1] repeating; 3 colours: [6.33 c0][6.33 c2][6.33 c1]; skewed 45°, width 3 (`RML:812-817`, `image.cpp:2461-2522`).

---

## 4. Resolved colours

Day = default "Blue" theme with default accent: it returns `ThemeColors` defaults directly (`TH:3980-4003, 9151-9166`).
Night = default night theme "Dark Blue" (`darkblue.attheme`, `TH:4007, 4027`) and the "Night" theme (`night.attheme`, `TH:4079`). Missing keys fall back to `fallbackKeys` then defaults (`TH:3608-3610`). ARGB hex.

| Key | Day (TC) | Night (`night.attheme`) | Dark Blue (`darkblue.attheme`) |
|---|---|---|---|
| avatar_nameInMessageRed (id0) | FFCC5049 `TC:184` | FFE88878 `:163` | FFE88878 `:159` |
| avatar_nameInMessageOrange (id1) | FFD67722 `TC:185` | FFE8AB5A `:166` | FFE8AB5A `:162` |
| avatar_nameInMessageViolet (id2) | FF955CDB `TC:186` | FF8C8DEA `:37` | FF8C8DEA `:40` |
| avatar_nameInMessageGreen (id3) | FF40A920 `TC:187` | FF7DD071 `:193` | FF7DD071 `:187` |
| avatar_nameInMessageCyan (id4) | FF309EBA `TC:188` | FF53CCC6 `:200` | FF53CCC6 `:192` |
| avatar_nameInMessageBlue (id5) | FF368AD1 `TC:189` | FF5CADEA `:357` | FF5CADEA `:343` |
| avatar_nameInMessagePink (id6) | FFC7508B `TC:190` | FFE8749A `:352` | FFE8749A `:338` |
| chat_inReplyLine | FF599FD8 `TC:407` | FF79C4FC `:134` | FF79C4FC `:135` |
| chat_outReplyLine | FF6EB969 `TC:408` | FF7ECEFF `:323` | FF9ACDFF `:310` |
| chat_outReplyLine2 | FF40A920 `TC:409` | -> outReplyLine FF7ECEFF | -> outReplyLine FF9ACDFF |
| chat_inReplyNameText | FF298ACF `TC:411,15` | FF79C4FC `:142` | FF79C4FC `:143` |
| chat_outReplyNameText | FF55AB4F `TC:412` | FF9FD9FF `:417` | FF9ACDFF `:401` |
| chat_inReplyMessageText | FF000000 `TC:414` | FFFFFFFF `:103` | FFFFFFFF `:104` |
| chat_outReplyMessageText | FF000000 `TC:415` | FFFFFFFF `:475` | FFFFFFFF `:455` |
| chat_inReplyMediaMessageText | FFA1AAB3 `TC:416` | FF7F8081 `:325` | FF798897 `:312` |
| chat_outReplyMediaMessageText | FF65B05B `TC:417` | FF94D3F6 `:419` | FF8FBCDF `:403` |
| chat_inReplyMediaMessageSelectedText | FF89B4C1 `TC:418` | FF8DB2D3 `:81` | FF8DB2D3 |
| chat_outReplyMediaMessageSelectedText | FF65B05B `TC:419` | FF94D3F6 `:499` | FFFFFFFF |
| chat_stickerReplyLine / NameText / MessageText | FFFFFFFF `TC:410,413,420` (forced white with wallpaper shader, `TH:9147-9150`) | default | default |
| chat_inQuote (composer only) | FF459BD8 `TC:575` | FF79C4FC `:135` | FF79C4FC `:136` |
| chat_outQuote (unused in bubbles) | FF6AB860 `TC:576` | -> outReplyLine | -> outReplyLine |
| chat_inForwardedNameText | FF3886C7 `TC:400` | FF77BCFC `:191` | FF79C4FC `:185` |
| chat_outForwardedNameText | FF55AB4F `TC:401` | FFACDDFF `:229` | FF8CC6FF `:220` |
| chat_messageLinkIn | FF2678B6 `TC:360` | FF79C4FC `:215` | FF79C4FC `:206` |
| chat_messageLinkOut | FF2678B6 `TC:361` | FFAEDFFF `:278` | FF9ACDFF `:268` |
| chat_messageTextIn / Out | FF000000 / FF000000 `TC:358-359` | FFFAFAFA / FFFAFAFA | FFFAFAFA / FFFAFAFA |
| chat_inBubble / chat_outBubble | FFFFFFFF / FFEFFFDE `TC:307,350` | FF1F2123 / FF366CAF | FF232E3B / FF3E618A |
| chat_outTimeText (reply spoilers, out) | FF70B15C `TC:443` | FF94D3F6 `:412` | FF8FBCDF |

**Important dark-theme override:** for "Night" (any accent) and "Dark Blue" with the default (home, id 0) accent, outgoing bubbles get the 4-stop gradient `#258DE5 -> #4272DF -> #8146D7 -> #9F3EAA` (`TH:1806-1820, 10214-10224`) and, because the gradient is dark, `chat_outReplyLine`, `chat_outReplyLine2`, `chat_outReplyNameText`, `chat_messageLinkOut`, `chat_outForwardedNameText`, `chat_outReplyMessageText`, `chat_outReplyMedia*` and `chat_messageTextOut` are all overwritten with **#FFFFFFFF** (`TH:686-733, 786-789`; white because perceived brightness <= 0.705, `TH:701-713`). So in default night mode the outgoing reply/quote is white line + white name + white text on `white @ 12%` (`#1EFFFFFF`).

Derived examples (day): incoming reply from a Blue (id 5) user: line `#FF368AD1`, name `#FF368AD1`, bg `#19368AD1`, text `#FF000000`. Outgoing (day): line `#FF6EB969`, name `#FF55AB4F`, bg `#196EB969`, text `#FF000000`. Incoming night (id 5): line/name `#FF5CADEA`, bg `#195CADEA`, text `#FFFFFFFF`.

---

## Top 12 facts

1. Reply name and reply text are both **14 dp** (`(2*fontSize+10)/3`), name **bold**; quote-in-text is **fontSize-2 = 14 dp** vs 16 dp body (`TH:8136-8140`, `QS:114`).
2. The reply panel spans the **full bubble content width** (12 dp in from each bubble edge, +6 on the tail side), not the text width (`CMC:20043-20052`).
3. Single-line reply panel = `9 + 14 + 14 + 4` = **~41 dp** tall; name top at +3, text top at +21, both at x = left + 11 (`CMC:17448, 20127-20195`).
4. Panel corners: **5** top-left/bottom-left, **4** bottom-right, top-right **10.2** when the reply is the first element in the bubble (else 4 / 5.67) (`RML:654-657`, `CMC:19996-20016`).
5. The left line is **3 dp** wide, flush with the panel edge, cut from a 10 dp-wide r=5 round-rect so its ends follow the panel corners (`RML:576-620`).
6. Background = line/name colour at **10%** alpha (incoming, day and night); outgoing **10% day / 12% dark** (`RML:440, 470`).
7. Premium multi-colour lines: 6.33 dp colour segments (2 or 3 per period), **45° diagonal**, colours c0 gap / c2 / c1 (`RML:164-173, 812-817`, `image.cpp:2461-2522`).
8. Quote reply: up to **5 lines**, mini_quote icon **16 dp** top-right inset 3 dp (2 when pinned-top), tinted line colour (`CMC:16822, 20135-20140`).
9. Thumbnail: **31 dp** (min(rect.h-10, 35)), radius **4** (circle for round video), at left+8, top+5 (`CMC:20096-20097, 16511-16515`).
10. Premium reply emoji: 7 (9 with quote) copies of the 20 dp emoji at **30% x per-item alpha**, anchored at right-15 / top+21, tinted line colour (`RML:706-746`).
11. Block quote in text: line + 10 dp text indent, bg radius **5** all corners, width = text + 24 (full width past 70%), pads 6/6 standalone or 8|6 top / 7 bottom (`CMC:14082-14098`, `MO:9174-9181`, `QS:96`).
12. Expandable quote collapses to `min(67.2 dp, h)` with a 24 dp fade and a 16 dp `arrow_more` at bottom-right rotating 0°->180°; deleted reply targets draw **no panel at all** (`MO:9229`, `CMC:14129-14152, 14246-14252`; `MO:4014-4019`).
