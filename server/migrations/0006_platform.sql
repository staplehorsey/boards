-- The Platform admin page (PLATFORM_ADMINS): a comped plan is set by the
-- operator and left alone by Stripe; a suspended workspace can't be opened
-- or written until it's unsuspended.
ALTER TABLE workspaces
    ADD COLUMN comped           boolean NOT NULL DEFAULT false,
    ADD COLUMN suspended        timestamptz,
    ADD COLUMN suspended_reason text;
