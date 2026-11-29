-- Bot profile and settings (docs/BOTMOTHER_SPEC.md 2 and 6.2).
--
-- One store for what BotMother (/setname, /setabouttext, /setuserpic,
-- /setinline, /setinlinegeo, /setinlinefeedback, /setmenubutton,
-- /setdomain, Configure Mini App, admin rights) and the Bot API
-- (setMyName, setMyShortDescription, setChatMenuButton, setMySettings,
-- setMyDefaultAdministratorRights) change. Everything here is public
-- profile data, plaintext, as a bot's description already is.

-- Display name (Bot API setMyName: 0-64 characters).
ALTER TABLE bots ADD COLUMN name TEXT NOT NULL DEFAULT '';
-- Short description, "About" (setMyShortDescription: 0-120 characters).
ALTER TABLE bots ADD COLUMN about TEXT NOT NULL DEFAULT '';
-- Upload id of the profile photo and of the description picture; NULL: none.
ALTER TABLE bots ADD COLUMN userpic TEXT;
ALTER TABLE bots ADD COLUMN description_pic TEXT;
-- Inline mode placeholder (shown after "@bot " in the input field).
ALTER TABLE bots ADD COLUMN inline_placeholder TEXT NOT NULL DEFAULT '';
-- /setinlinegeo: ask for the user's location with each inline query.
ALTER TABLE bots ADD COLUMN inline_geo INTEGER NOT NULL DEFAULT 0;
-- /setinlinefeedback: chosen_inline_result for 1 in N choices
-- (0 = off, 1, 10, 100, 1000; setMySettings.inline_feedback_share_denominator).
ALTER TABLE bots ADD COLUMN inline_feedback INTEGER NOT NULL DEFAULT 0;
-- Default menu button for every 1:1 chat: JSON MenuButton
-- ({"type":"commands"} | {"type":"web_app","text","web_app":{"url"}} |
-- {"type":"default"}).
ALTER TABLE bots ADD COLUMN menu_button TEXT NOT NULL DEFAULT '{"type":"default"}';
-- Login widget domain (/setdomain).
ALTER TABLE bots ADD COLUMN domain TEXT NOT NULL DEFAULT '';
-- Main Mini App: JSON {"url","splash_icon","splash_light","splash_dark","mode"} or NULL.
ALTER TABLE bots ADD COLUMN main_app TEXT;
-- setMyDefaultAdministratorRights for groups and for channels (JSON
-- ChatAdministratorRights) or NULL.
ALTER TABLE bots ADD COLUMN admin_rights_groups TEXT;
ALTER TABLE bots ADD COLUMN admin_rights_channels TEXT;
-- setMySettings flags (JSON object of booleans; see bots.rs SETTINGS).
ALTER TABLE bots ADD COLUMN settings TEXT NOT NULL DEFAULT '{}';

-- Direct-link Mini Apps (/newapp, /myapps, /editapp, /deleteapp) and games
-- (/newgame ... /deletegame). Link: <link domain>/<bot>/<short_name>.
CREATE TABLE bot_apps (
    bot_account TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    -- 'app' or 'game'.
    kind        TEXT NOT NULL,
    short_name  TEXT NOT NULL,
    title       TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    photo       TEXT,
    gif         TEXT,
    url         TEXT NOT NULL DEFAULT '',
    created_day INTEGER NOT NULL,
    PRIMARY KEY (bot_account, kind, short_name)
);
