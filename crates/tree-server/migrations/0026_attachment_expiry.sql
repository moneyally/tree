-- Attachments with their own expiry and an early-delete token (PROTOCOL.md
-- 8.17, stories). Both optional: absent, the attachment lives for the
-- mailbox TTL and only the purge deletes it, as before.
--
-- `expires_at`: unix seconds, rounded up to the minute; the purge deletes
-- the blob then. `delete_sha`: SHA-256 of a random token only the uploader
-- holds; `DELETE /v1/attachments/{id}` with the token deletes the blob
-- early. Neither names the uploader.
ALTER TABLE uploads ADD COLUMN expires_in INTEGER;
ALTER TABLE uploads ADD COLUMN delete_sha BLOB;
ALTER TABLE attachments ADD COLUMN expires_at INTEGER;
ALTER TABLE attachments ADD COLUMN delete_sha BLOB;
CREATE INDEX attachments_expires ON attachments(expires_at) WHERE expires_at IS NOT NULL;
