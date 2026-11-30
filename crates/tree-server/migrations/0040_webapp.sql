-- Mini apps (docs/BOTFATHER_SPEC.md 3, 7.3, 7.4; server src/webapp.rs).
-- Numbered 0040 so that it does not collide with migrations other branches
-- add meanwhile (sqlx applies every one not yet applied).

-- One launch of a bot's mini app by one device of a person. `id` is the
-- query_id the launch carries in its initData when the bot may answer it
-- (answerWebAppQuery: inline button, menu button, attachment menu), else an
-- id only the device knows. Bound to (bot, user, device, chat_instance);
-- answered once; expires.
CREATE TABLE webapp_launches (
    id             TEXT PRIMARY KEY,
    bot_account    TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    user_account   TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    device_id      TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    kind           TEXT NOT NULL,
    chat_instance  TEXT NOT NULL DEFAULT '',
    -- X25519 public key (32 bytes) the device opens the bot's answers with
    -- (HPKE, RFC 9180): the server only stores sealed answers.
    answer_key     BLOB,
    with_query     INTEGER NOT NULL DEFAULT 0,
    created        INTEGER NOT NULL,
    expires        INTEGER NOT NULL,
    answered       INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX webapp_launches_user ON webapp_launches(bot_account, user_account, created);
CREATE INDEX webapp_launches_expires ON webapp_launches(expires);

-- answerWebAppQuery results waiting for the device that launched (sealed to
-- its answer key; the device sends the message itself, through MLS).
CREATE TABLE webapp_answers (
    query_id    TEXT PRIMARY KEY,
    device_id   TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    bot_account TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    sealed      TEXT NOT NULL,
    created     INTEGER NOT NULL
);
CREATE INDEX webapp_answers_device ON webapp_answers(device_id);

-- savePreparedInlineMessage: sealed to the answer key of the user's latest
-- launch of this bot's mini app (shareMessage is called from it).
CREATE TABLE webapp_prepared (
    id           TEXT PRIMARY KEY,
    bot_account  TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    user_account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    launch_id    TEXT NOT NULL,
    sealed       TEXT NOT NULL,
    -- JSON {allow_user_chats, allow_bot_chats, allow_group_chats, allow_channel_chats}.
    allow        TEXT NOT NULL,
    expires      INTEGER NOT NULL
);

-- savePreparedKeyboardButton: a KeyboardButton (request_users,
-- request_chat or request_managed_bot) the bot stored for one user.
CREATE TABLE webapp_buttons (
    id           TEXT PRIMARY KEY,
    bot_account  TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    user_account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    button       TEXT NOT NULL,
    expires      INTEGER NOT NULL
);

-- CloudStorage, per (user, bot): `k` is an HMAC of the key and `v` the
-- AEAD-sealed key and value, both under a key only the user's own devices
-- hold (tree-client webapp.rs). The server stores opaque bytes.
CREATE TABLE webapp_storage (
    user_account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    bot_account  TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    k            BLOB NOT NULL,
    v            BLOB NOT NULL,
    PRIMARY KEY (user_account, bot_account, k)
);

-- What a person allowed a bot from its mini app: requestWriteAccess
-- (initData user.allows_write_to_pm) and requestEmojiStatusAccess
-- (setUserEmojiStatus).
CREATE TABLE webapp_access (
    user_account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    bot_account  TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    write_access INTEGER NOT NULL DEFAULT 0,
    emoji_status INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_account, bot_account)
);

-- Chat join request queries (Bot API 10.1): a bot that processes join
-- requests registers one when a request reaches it; sendChatJoinRequestWebApp
-- adds the mini app the requester is shown; answerChatJoinRequestQuery
-- resolves it. `chat` is the group id in hex, as the gateway names chats.
CREATE TABLE webapp_join_queries (
    id           TEXT PRIMARY KEY,
    bot_account  TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    chat         TEXT NOT NULL,
    user_account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    url          TEXT,
    result       TEXT,
    created      INTEGER NOT NULL,
    expires      INTEGER NOT NULL
);
CREATE INDEX webapp_join_user ON webapp_join_queries(user_account);
