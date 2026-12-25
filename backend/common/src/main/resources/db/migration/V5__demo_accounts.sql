-- Demo accounts: made by "Try the demo" with sample emails, no Gmail. The worker deletes
-- them a day later; ON DELETE CASCADE removes their emails, cards and deadlines too.
ALTER TABLE users ADD COLUMN demo BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX users_demo_created ON users (created_at) WHERE demo;
