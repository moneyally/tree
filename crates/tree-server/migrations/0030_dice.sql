-- Dice (crates/tree-server/src/dice.rs): the face of each throw, drawn by
-- the server and signed for the message id, so that no sender picks it.
-- The same id always gets the same face (no re-rolling one message); kept
-- one day. The server learns only that an account threw a die, never in
-- which chat (the message itself is end-to-end encrypted).
CREATE TABLE dice_throws (
    id         TEXT PRIMARY KEY,
    account_id TEXT NOT NULL,
    emoji      TEXT NOT NULL,
    value      INTEGER NOT NULL,
    at         INTEGER NOT NULL
);
CREATE INDEX dice_throws_account ON dice_throws(account_id, at);
