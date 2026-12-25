-- Gmail sync state shown to the user: when the last sync finished.
ALTER TABLE mail_accounts ADD COLUMN last_synced_at TIMESTAMPTZ;
