-- Two-step verification (wave A3): a recovery password adds to the recovery
-- phrase. The server keeps only, per account, a lookup id derived from the
-- phrase and the hint encrypted under a key derived from the phrase
-- (tree-core recovery.rs). It never sees the password or the hint.
CREATE TABLE recovery_password (
    account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    lookup     BLOB NOT NULL UNIQUE,  -- 32 bytes
    hint       BLOB NOT NULL,         -- AES-256-GCM nonce || ciphertext
    set_day    INTEGER NOT NULL
);
