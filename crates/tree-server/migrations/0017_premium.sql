-- Secretgram Premium (docs/PARITY.md 14): a subscription from a person to
-- the service (never between people, rule 5). The server keeps who and
-- until when; it signs that with its premium key so other members' devices
-- can check a member's premium look without asking the server.

CREATE TABLE premium (
    account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    -- Unix seconds; premium while now < until.
    until      INTEGER NOT NULL,
    -- 'operator' (granted by hand) or the store the purchase came from.
    source     TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);
