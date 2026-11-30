-- Passkeys (wave A3, src/passkeys.rs): WebAuthn credentials that let a new
-- device join its account. Only the public key, the COSE algorithm, a name and
-- days are kept.
CREATE TABLE passkeys (
    id            TEXT PRIMARY KEY,            -- credential id, base64url
    account_id    TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    public_key    BLOB NOT NULL,               -- SubjectPublicKeyInfo DER
    alg           INTEGER NOT NULL,            -- -7 ES256, -8 EdDSA
    name          TEXT NOT NULL,
    created_day   INTEGER NOT NULL,
    last_used_day INTEGER,
    sign_count    INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX passkeys_account ON passkeys (account_id);
