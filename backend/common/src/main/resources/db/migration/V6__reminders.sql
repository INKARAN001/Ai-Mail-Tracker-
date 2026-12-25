-- Reminders: a daily digest in the user's own Gmail inbox, plus the "Needs attention" panel.
ALTER TABLE users ADD COLUMN digest_enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- One digest per user per day: a second worker run that overlaps the first can't send twice.
CREATE UNIQUE INDEX reminders_one_digest_a_day ON reminders (user_id, send_at) WHERE kind = 'DIGEST';
