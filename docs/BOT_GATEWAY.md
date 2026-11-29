# Bot gateway

Tree runs no bots. A bot's developer runs the **bot gateway**
(`crates/tree-bot-gateway`, binary `tree-bot-gateway`) on their own server.
The gateway is the bot's device: it holds the bot's MLS keys and device key
in an encrypted profile, receives and decrypts what members send the bot,
and offers the bot's own code a small local HTTP API in a widely used bot
HTTP API style. Protocol: PROTOCOL.md 8.16; payloads: APP_PROTOCOL.md 11.

**Whoever runs the gateway reads everything the bot is sent**, in
plaintext: that is what a bot is. With `bot.privacy_mode` applied (the
default) members' devices send a bot in a group only what is addressed to
it (commands, mentions, replies to its messages, presses of its buttons)
plus the member list and names; in a 1:1 chat everything; with the switch
released, everything in its groups. Never shared history, never people's
recovery data (bots have none) or phone numbers (Tree has none).

## Setting up

1. In the app: Bots → create a bot (`…bot` username). The token is shown
   once. Keep it secret: it is the bot.
2. On your server, register the gateway (secrets come from the environment
   or standard input, never the command line):

   ```sh
   export TREE_GATEWAY_PASSPHRASE='…'   # encrypts the gateway's profile
   export TREE_BOT_TOKEN='…'            # from step 1
   tree-bot-gateway init --server https://your.tree.server --profile bot.db
   unset TREE_BOT_TOKEN
   ```

   The gateway makes a device key, asks the server for a challenge, signs it
   with the key and registers the device with the token. The token is not
   written to disk; the profile keeps only its SHA-256, to check the local
   API.
3. Run it: `tree-bot-gateway run --profile bot.db` (listens on
   `127.0.0.1:8081`; `--listen`, `--poll`). A non-loopback address needs
   `--allow-remote`; then put TLS and a firewall in front: the token is the
   API's only protection.

**One gateway per bot.** Registering removes every other device of the bot.
If the token leaks, rotate it in the app: the old token and the gateway
device registered with it stop at once (also a thief's). Then register
again with the same profile, which keeps the device and its waiting
messages:

```sh
TREE_BOT_TOKEN='<new token>' tree-bot-gateway reregister --profile bot.db
```

## Local API

Every call carries the token: `Authorization: Bearer <token>` on
`/v1/<method>`, or the path `/bot<token>/<method>` (keep such URLs out of
logs). Parameters as a JSON body, a query string, an
`application/x-www-form-urlencoded` form or `multipart/form-data` (objects
such as `reply_markup` or `scope` then as JSON strings). Answers are
`{"ok": true, "result": …}` or `{"ok": false, "error_code": …, "description": …}`.
Ids are strings: a chat id is the group id in hex, a user id the member id
in hex, a message id the message's hex id.

| Method | Parameters | Result |
| --- | --- | --- |
| `getMe` | — | `id` (bot account), `username`, `is_bot`, `can_join_groups`, `can_read_all_group_messages` (privacy mode released), `supports_inline_queries` |
| `getUpdates` | `offset`, `limit` (1-100), `timeout` (0-50 s, long poll) | updates with `update_id` ≥ `offset`; updates before `offset` are confirmed and dropped. Refused (`409`) while a webhook is set |
| `sendMessage` | `chat_id`, `text`, `parse_mode`/`entities`, `reply_to_message_id`/`reply_parameters`, `message_thread_id`, `disable_notification`, `reply_markup` (every kind, below) | the message |
| `answerCallbackQuery` | `callback_query_id`, `text` (≤ 200), `show_alert` | `true`; shown to the presser only, once |
| `leaveChat` | `chat_id` | `true` |
| `setWebhook` | `url` (`https://`, or `http://` to this machine), `secret_token` | `true`; updates are then posted there with `X-Tree-Bot-Api-Secret-Token` |
| `deleteWebhook`, `getWebhookInfo` | — | `true`; `url`, `pending_update_count`, `last_error_message` |
| `logOut`, `close` | — | `true`; the gateway stops (receiving and the local API; `run` exits) and keeps its profile. `close` answers `429` with `parameters.retry_after` in the first 10 minutes after the start |

`getMe` answers a BotFullInfo: also `supports_guest_queries`,
`inline_query_placeholder`, `needs_inline_query_location`,
`can_connect_to_business`, `has_main_web_app`, `has_topics_enabled`,
`allows_users_to_create_topics`, `has_topic_sidebar`, `can_manage_bots`,
`supports_join_request_queries`. `sendMessage` also takes
`reply_parameters` (`message_id`, `quote`) and answers the stored Message
(with `from`).

The bot itself (Bot API 10.5 names, parameters and limits; the same store
BotFather writes, server `PUT /v1/bots/gateway/profile`, signed by the
gateway device):

| Method | Notes |
| --- | --- |
| `setMyCommands`, `deleteMyCommands`, `getMyCommands` | `commands` (≤ 100; 1-32 of a-z 0-9 _; description 1-256; `is_ephemeral`), `scope` (all 7 BotCommandScope types; chat scopes only for the bot's chats), `language_code`. `getMyCommands` returns the list of exactly that scope and language, `[]` if none |
| `setMyName`/`getMyName`, `setMyDescription`/`getMyDescription`, `setMyShortDescription`/`getMyShortDescription` | 0-64 / 0-512 / 0-120 characters, per `language_code`; `""` removes the dedicated text; a get falls back to the default text |
| `setMyProfilePhoto`, `removeMyProfilePhoto` | `photo`: InputProfilePhotoStatic, a .JPG sent as `attach://<name>` in `multipart/form-data` (≤ 5 MB); encrypted and uploaded like BotFather's /setuserpic. Animated photos are refused |
| `setChatMenuButton`, `getChatMenuButton` | without `chat_id` the default button; with it one private chat's own (MenuButtonDefault removes it). People's apps read their chat's with `GET /v1/bots/{id}/chats/{chat}` |
| `setMyDefaultAdministratorRights`, `getMyDefaultAdministratorRights` | `rights`, `for_channels`; without `rights` cleared |
| `setMySettings` | every 10.5 field; `can_connect_to_business` true is refused (`403 NOT_DECIDED`); `callback_query_mode` `inline` sends presses with `inline_message_id` instead of `message`. Read back with `getMe` (10.5 has no getMySettings) |

Messages (each onto an engine call; `crates/tree-bot-gateway/src/messages.rs`):

| Method | Engine | Limits here |
| --- | --- | --- |
| `editMessageText` | `edit_bot_message` (`Edit` payload with `kb`) | text, entities and buttons; no inline messages |
| `deleteMessage`, `deleteMessages` (1-100, unknown ids skipped) | `delete_for_all`, `delete_as_moderator` | another member's message only with the `delete` permission (also in a 1:1 chat) |
| `sendChatAction` | `bot_typing` (`Typing`) | `typing` only |
| `pinChatMessage`, `unpinChatMessage` (none: the last sent pinned one), `unpinAllChatMessages` | `pin_message`, `unpin_message`, `pins` | |
| `sendPoll`, `stopPoll` | `create_poll`, `close_poll` | 2-10 options, one correct answer, open 5 s to 30 days; no description, media, buttons or reply |
| `sendLocation`, `editMessageLiveLocation`, `stopMessageLiveLocation` | `send_location`, `start_live_location`, `update_live_location`, `stop_live_location` | `live_period` 900, 3600 or 28800; no buttons or reply |
| `setMessageReaction` | `react` | one emoji reaction; no custom emoji, no paid ones |

Updates:

```json
{"update_id": 7, "message": {"message_id": "…", "from": {"id": "<member>", "is_bot": false, "first_name": "Alice", "account": "<account, as the group's roster names it>"}, "chat": {"id": "<group hex>", "type": "group", "title": null}, "date": 1790000000, "text": "/start@quiz_bot"}}
{"update_id": 8, "callback_query": {"id": "…", "from": {…}, "message": {"message_id": "…", "chat": {…}}, "data": "vote:yes"}}
```

Updates are kept in the encrypted profile until confirmed (at most
10,000). Only chats the bot's device accepted give updates: chats people
start with it, and groups while `bot.join_groups` is applied.

Everything else the engine carries (`rich.rs`, `markup.rs`, `parse.rs`,
`inline.rs`, `chats.rs`, `stickersets.rs`; engine `tree_client::bot_kit`):

| Method | Notes |
| --- | --- |
| `reply_markup` on every send | all InlineKeyboardButton kinds (`callback_data`, `url`, `login_url` opened as its URL, `switch_inline_query`, `_current_chat`, `_chosen_chat`, `copy_text`, `callback_game`, `web_app`, `style`), ReplyKeyboardMarkup (`is_persistent`, `resize_keyboard`, `one_time_keyboard`, `input_field_placeholder`, `selective`; KeyboardButton `request_users`, `request_chat`, `request_contact` = the person's contact card, `request_location`, `request_poll`, `web_app`), ReplyKeyboardRemove, ForceReply. `pay` is refused (money) |
| `parse_mode`, `entities`, `caption_entities` | `HTML`, `MarkdownV2`, `Markdown` onto the engine's entities (UTF-16 offsets) |
| `editMessageReplyMarkup`, `editMessageCaption`, `editMessageText` with buttons | the engine's `Edit` carries buttons (`kb`) |
| `sendPhoto`, `sendDocument`, `sendVideo`, `sendAnimation`, `sendVoice`, `sendAudio`, `sendVideoNote`, `sendMediaGroup` | multipart upload, an http(s) URL the gateway fetches, or a `file_id`; up to 50 MB (photos 10 MB); `caption`, `has_spoiler`, `thumbnail` |
| `sendSticker` | a sticker's `file_id`, or an image (made a one-sticker pack) |
| `getFile` and `GET /file/bot<token>/<file_path>` | the gateway downloads and decrypts; up to 20 MB. A `file_id` is a hash of the file's secret, never the secret |
| `forwardMessage(s)`, `copyMessage(s)` | text, files, places, stickers, contact cards, dice |
| `sendVenue` | a place with title and address (`Location.venue`) |
| `sendContact` | Secretgram has no phone numbers: `phone_number` names an account (id or `@username`); the person gets a contact card |
| `sendDice` | 🎲 🎯 🏀 ⚽ 🎳 🎰; the server draws the face and signs it for the message id (`/v1/dice`), so no sender picks it; every device checks the signature |
| `sendGame`, `setGameScore`, `getGameHighScores` | BotFather games; the Play button (`callback_game`) gives `callback_query.game_short_name`, `answerCallbackQuery url` opens the game; scores show as "X scored N in Game" |
| `answerInlineQuery` | updates `inline_query`, `chosen_inline_result` (as `/setinlinefeedback` says). Results: article, photo, gif, mpeg4_gif, video, audio, voice, document, location, venue and all `cached_*`; URLs are fetched by the gateway and uploaded encrypted. `button` (start parameter or web app), `next_offset`, `cache_time`, `is_personal` |
| `getChat`, `getChatMember`, `getChatMemberCount`, `getChatAdministrators` | from the group's state on the bot's device |
| `banChatMember`, `unbanChatMember`, `restrictChatMember`, `promoteChatMember`, `setChatAdministratorCustomTitle`, `setChatPermissions`, `setChatTitle`, `setChatDescription`, `setChatPhoto`, `deleteChatPhoto` | MLS commits the members' devices check against the bot's admin rights |
| `exportChatInviteLink`, `createChatInviteLink`, `editChatInviteLink`, `revokeChatInviteLink`, `approveChatJoinRequest`, `declineChatJoinRequest` | the engine's invite links (`invites.rs`) |
| forum topics (12 methods), `getForumTopicIconStickers` | `topics.rs`; icons are emoji, so the icon sticker list is empty |
| `uploadStickerFile`, `createNewStickerSet`, `addStickerToSet`, `getStickerSet`, `getCustomEmojiStickers`, `setStickerPositionInSet`, `deleteStickerFromSet`, `replaceStickerInSet`, `setStickerEmojiList`, `setStickerKeywords`, `setStickerSetTitle`, `setStickerSetThumbnail`, `setCustomEmojiStickerSetThumbnail`, `deleteStickerSet` | Secretgram sticker packs: every change publishes a new pack; `StickerSet.link` is the pack link people install. Static images only; masks are refused |
| `getUserProfilePhotos` | the photo the member shows in a chat the bot shares with them |

Inline mode, end to end: "@bot query" typed in a chat goes encrypted to
the bot's devices only (in that chat if the bot is in it, else in the
person's 1:1 chat with the bot, made on demand); the answer goes to the
asker only; the chosen result is the person's own message with "via @bot".
Callback buttons in inline results are refused: a press could not reach a
bot that is not in the chat.

## Limits

- Not built: the managed-bot methods (only people create bots here).
- Business connection methods, checklists sent for a business account,
  paid media, Stars, gifts, invoices and payments: money or business
  (⛔, the owner decides; 변호사 확인 필요).
- Bot payments and tips are locked off (`AlwaysOff`) until identity
  verification and legal review (stage 4, 변호사 확인 필요). Bots never pay
  out points.
