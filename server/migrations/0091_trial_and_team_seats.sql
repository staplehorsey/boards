-- The hosted plans (docs/PRICING.md, "Chosen pricing"): no Free plan. A new
-- workspace starts a 14-day trial (Team features, 3 editors, 5 GB, 25 AI
-- credits); then it chooses Solo or Team, or turns read-only (nothing is
-- deleted). Team is annual: a base with 10 editor seats and 10-seat packs.
-- Enterprise is a custom plan a platform admin sets by hand.
ALTER TABLE workspaces
    ADD COLUMN trial_ends          timestamptz,
    -- Team: 10-seat packs bought on top of the base's 10 seats.
    ADD COLUMN seat_packs          int NOT NULL DEFAULT 0,
    -- Packs removed take effect at the renewal: what is billed from then, and when.
    ADD COLUMN seat_packs_next     int,
    ADD COLUMN seat_packs_change   timestamptz,
    -- A custom (Enterprise) plan: seats, storage, AI credits a month, price and a note.
    ADD COLUMN custom_seats        int,
    ADD COLUMN custom_storage_gb   int,
    ADD COLUMN custom_ai_credits   int,
    ADD COLUMN custom_price_cents  bigint,
    ADD COLUMN custom_note         text;

-- Workspaces made before (on the Free plan) start their trial now.
UPDATE workspaces SET plan = 'trial', trial_ends = now() + interval '14 days' WHERE plan = 'free';
