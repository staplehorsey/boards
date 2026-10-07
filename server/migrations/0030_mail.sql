-- Email that goes out through a queue (mail.rs): every message is a row here
-- first, so a request never waits on the mail server, a failed send is tried
-- again later, and a restart loses nothing.
CREATE TABLE mail_outbox (
    mail_id         uuid        PRIMARY KEY,
    to_email        text        NOT NULL,
    subject         text        NOT NULL,
    body_text       text        NOT NULL,
    body_html       text,
    unsubscribe_url text,                            -- List-Unsubscribe (one click)
    kind            text        NOT NULL DEFAULT 'other',
    created         timestamptz NOT NULL DEFAULT now(),
    not_before      timestamptz NOT NULL DEFAULT now(),
    attempts        integer     NOT NULL DEFAULT 0,
    sent            timestamptz,
    failed          timestamptz,                     -- gave up after the last attempt
    last_error      text
);
CREATE INDEX mail_outbox_due ON mail_outbox (not_before) WHERE sent IS NULL AND failed IS NULL;
CREATE INDEX mail_outbox_to ON mail_outbox (lower(to_email), created DESC);

-- Notifications by email (notify_mail.rs). A notification is looked at once
-- for email (`email_state`: queued, or why it wasn't sent); those made before
-- email notifications existed are left alone.
ALTER TABLE notifications ADD COLUMN email_state text;
UPDATE notifications SET email_state = 'before-email';
CREATE INDEX notifications_email_pending ON notifications (created) WHERE email_state IS NULL;

-- Things a person hears of by email only (not in the inbox): reactions to
-- their comments. Turned into email by the same worker.
CREATE TABLE mail_events (
    event_id     uuid        PRIMARY KEY,
    user_id      uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    kind         text        NOT NULL,               -- reaction
    workspace_id uuid        NOT NULL REFERENCES workspaces ON DELETE CASCADE,
    actor_id     uuid        REFERENCES users ON DELETE SET NULL,
    item_id      uuid        NOT NULL,               -- the comment
    board_id     uuid,
    detail       text        NOT NULL DEFAULT '',    -- the emoji
    created      timestamptz NOT NULL DEFAULT now(),
    email_state  text
);
CREATE INDEX mail_events_pending ON mail_events (created) WHERE email_state IS NULL;

-- The person's time zone, as the app reports it (account.update-profile
-- {tz-region, gmt-offset}), for the daily digest's morning; when the last
-- digest went out; and the secret of their unsubscribe links.
ALTER TABLE users
    ADD COLUMN tz_region   text,
    ADD COLUMN gmt_offset  integer,
    ADD COLUMN digest_sent timestamptz,
    ADD COLUMN mail_token  text UNIQUE;
