-- The time (Stripe's `created`, seconds) of the last subscription event applied
-- to a workspace: Stripe doesn't keep their order, and an older one arriving
-- late must not undo a newer one (billing::apply_event).
ALTER TABLE workspaces ADD COLUMN stripe_event_at bigint;
