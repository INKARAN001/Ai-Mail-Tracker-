-- Ai Mail Tracker MVP schema. Tables follow the "Data model" section of the project plan,
-- plus push_subscriptions (needed by POST /push/subscribe, missing from the plan).
-- Emails keep extracted fields and a summary only, never the full body.

CREATE TABLE users (
    id                  UUID PRIMARY KEY,
    email               VARCHAR(320) NOT NULL UNIQUE,
    name                VARCHAR(200),
    google_subject      VARCHAR(64)  NOT NULL UNIQUE,
    digest_time         TIME         NOT NULL DEFAULT '07:30',
    timezone            VARCHAR(64)  NOT NULL DEFAULT 'Asia/Colombo',
    auto_clean_enabled  BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE mail_accounts (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    provider            VARCHAR(16)  NOT NULL DEFAULT 'GMAIL',
    email_address       VARCHAR(320) NOT NULL,
    refresh_token_enc   TEXT,
    history_id          BIGINT,
    watch_expires_at    TIMESTAMPTZ,
    status              VARCHAR(16)  NOT NULL DEFAULT 'CONNECTED',
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (provider, email_address)
);
-- MVP rule: one mail account per user.
CREATE UNIQUE INDEX mail_accounts_one_per_user ON mail_accounts (user_id);

CREATE TABLE emails (
    id                  UUID PRIMARY KEY,
    account_id          UUID         NOT NULL REFERENCES mail_accounts (id) ON DELETE CASCADE,
    gmail_message_id    VARCHAR(64)  NOT NULL,
    gmail_thread_id     VARCHAR(64)  NOT NULL,
    from_email          VARCHAR(320),
    from_name           VARCHAR(200),
    subject             TEXT,
    snippet             TEXT,
    received_at         TIMESTAMPTZ  NOT NULL,
    category            VARCHAR(24),
    priority            SMALLINT     CHECK (priority BETWEEN 1 AND 5),
    priority_reason     TEXT,
    needs_action        BOOLEAN      NOT NULL DEFAULT FALSE,
    summary             TEXT,
    ai_json             JSONB,
    processed_at        TIMESTAMPTZ,
    archived_by_app     BOOLEAN      NOT NULL DEFAULT FALSE,
    UNIQUE (account_id, gmail_message_id)
);
CREATE INDEX emails_account_received ON emails (account_id, received_at DESC);
CREATE INDEX emails_thread ON emails (account_id, gmail_thread_id);

CREATE TABLE processes (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type                VARCHAR(24)  NOT NULL DEFAULT 'APPLICATION',
    company             VARCHAR(200) NOT NULL,
    role                VARCHAR(200),
    stage               VARCHAR(24)  NOT NULL,
    source              VARCHAR(32),
    applied_at          TIMESTAMPTZ,
    last_activity_at    TIMESTAMPTZ,
    next_follow_up_at   TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX processes_user_type ON processes (user_id, type);

CREATE TABLE process_events (
    id                  UUID PRIMARY KEY,
    process_id          UUID         NOT NULL REFERENCES processes (id) ON DELETE CASCADE,
    email_id            UUID         REFERENCES emails (id) ON DELETE SET NULL,
    from_stage          VARCHAR(24),
    to_stage            VARCHAR(24)  NOT NULL,
    created_by          VARCHAR(8)   NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE deadlines (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    email_id            UUID         REFERENCES emails (id) ON DELETE SET NULL,
    process_id          UUID         REFERENCES processes (id) ON DELETE CASCADE,
    title               VARCHAR(300) NOT NULL,
    due_at              TIMESTAMPTZ  NOT NULL,
    kind                VARCHAR(16)  NOT NULL,
    done                BOOLEAN      NOT NULL DEFAULT FALSE
);
CREATE INDEX deadlines_user_due ON deadlines (user_id, due_at) WHERE NOT done;

CREATE TABLE reminders (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    deadline_id         UUID         REFERENCES deadlines (id) ON DELETE CASCADE,
    process_id          UUID         REFERENCES processes (id) ON DELETE CASCADE,
    kind                VARCHAR(16)  NOT NULL,
    send_at             TIMESTAMPTZ  NOT NULL,
    sent_at             TIMESTAMPTZ,
    channel             VARCHAR(16)  NOT NULL
);
CREATE INDEX reminders_due ON reminders (send_at) WHERE sent_at IS NULL;

CREATE TABLE corrections (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    email_id            UUID         REFERENCES emails (id) ON DELETE SET NULL,
    field               VARCHAR(32)  NOT NULL,
    old_value           TEXT,
    new_value           TEXT,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX corrections_user_recent ON corrections (user_id, created_at DESC);

CREATE TABLE sender_rules (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    pattern             VARCHAR(320) NOT NULL,
    category            VARCHAR(24),
    priority            SMALLINT     CHECK (priority BETWEEN 1 AND 5),
    archive             BOOLEAN      NOT NULL DEFAULT FALSE,
    learned             BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (user_id, pattern)
);

CREATE TABLE push_subscriptions (
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    endpoint            TEXT         NOT NULL UNIQUE,
    p256dh              TEXT         NOT NULL,
    auth                TEXT         NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);
