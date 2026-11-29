-- Bot API 10.5 "bot itself" methods (docs/BOTFATHER_SPEC.md 5.3,
-- docs/PARITY.md 13). Additive to 0018: the default-language name,
-- description and short description and the default command list stay in
-- the `bots` columns (BotFather writes them); what the Bot API keeps per
-- language, per command scope and per chat lives here. All of it goes
-- through `bots::apply_profile`.

-- setMyName / setMyDescription / setMyShortDescription with a
-- language_code (api.html "setMyName": "Pass an empty string to remove the
-- dedicated name for the given language" -> the row is deleted).
CREATE TABLE bot_texts (
    bot_account TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    -- 'name', 'description' or 'about' (short description).
    field       TEXT NOT NULL,
    -- Two-letter ISO 639-1 code, lowercase.
    language    TEXT NOT NULL,
    value       TEXT NOT NULL,
    PRIMARY KEY (bot_account, field, language)
);

-- setMyCommands / deleteMyCommands per BotCommandScope and language_code
-- (api.html "Determining list of commands"). Scope keys: 'default',
-- 'all_private_chats', 'all_group_chats', 'all_chat_administrators',
-- 'chat:<chat>', 'chat_administrators:<chat>', 'chat_member:<chat>:<user>'
-- (chat = group id in hex, user = member id in hex). The default scope
-- with no language stays in bots.commands.
CREATE TABLE bot_command_lists (
    bot_account TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    scope       TEXT NOT NULL,
    language    TEXT NOT NULL DEFAULT '',
    -- JSON array of BotCommand.
    commands    TEXT NOT NULL,
    PRIMARY KEY (bot_account, scope, language)
);

-- setChatMenuButton with chat_id: the menu button of one private chat
-- (group id in hex). No row: MenuButtonDefault (the bot's default button
-- in bots.menu_button applies).
CREATE TABLE bot_chat_menu_buttons (
    bot_account TEXT NOT NULL REFERENCES bots(account_id) ON DELETE CASCADE,
    chat        TEXT NOT NULL,
    button      TEXT NOT NULL,
    PRIMARY KEY (bot_account, chat)
);
