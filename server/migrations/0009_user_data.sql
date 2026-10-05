-- The user's settings and preferences (account.update-user-data): the
-- client's user data, as transit JSON, so every browser the user opens has them.
ALTER TABLE users ADD COLUMN data text NOT NULL DEFAULT '["^ "]';
