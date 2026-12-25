-- Browser push: one notification per reminder item. An item is a deadline, or a card's bounce
-- or silence; send_at is its due time or the card's last news, so new silence means a new push.
CREATE UNIQUE INDEX reminders_one_push_per_item
    ON reminders (user_id, kind, COALESCE(deadline_id, process_id), send_at) WHERE channel = 'PUSH';
CREATE INDEX push_subscriptions_user ON push_subscriptions (user_id);
