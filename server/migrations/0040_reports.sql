-- Bug and abuse reports (the original's app.report.bug.* and
-- app.report.abuse.*), read only by the people who run the server (Platform
-- admin). A bug report starts as a 'draft' when the client asks where to put
-- its state snapshot (account.presign-bug-report) and becomes 'new' when it is
-- sent (account.notify-bug-report); an abuse report (items.report-abuse) is
-- 'new' at once. Admins move reports on to 'triaged' and 'resolved'.
CREATE TABLE reports (
    report_id            uuid PRIMARY KEY,
    kind                 text NOT NULL CHECK (kind IN ('bug', 'abuse')),
    status               text NOT NULL DEFAULT 'new' CHECK (status IN ('draft', 'new', 'triaged', 'resolved')),
    reporter_id          uuid REFERENCES users (user_id) ON DELETE SET NULL,
    workspace_id         uuid,
    item_id              uuid,
    description          text NOT NULL DEFAULT '',
    allow_support_access boolean NOT NULL DEFAULT false,
    -- What the client sent along: page URL, browser (user agent), app version, item title.
    context              jsonb NOT NULL DEFAULT '{}',
    -- The state snapshot of a bug report (gzipped EDN, under STORAGE_DIR/reports).
    upload_hash          text,
    state_size           bigint,
    admin_note           text NOT NULL DEFAULT '',
    created              timestamptz NOT NULL DEFAULT now(),
    updated              timestamptz NOT NULL DEFAULT now(),
    handled_by           uuid REFERENCES users (user_id) ON DELETE SET NULL
);
CREATE INDEX reports_list ON reports (status, kind, created DESC);
CREATE INDEX reports_reporter ON reports (reporter_id, created DESC);
