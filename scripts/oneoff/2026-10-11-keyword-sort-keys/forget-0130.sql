-- For a database that ran the server between 06b5cad and the removal of its start-up repair:
-- that server applied migration 0130 (the `repairs` table), which no longer exists, so sqlx
-- refuses to start ("migration 130 was previously applied but is missing"). This forgets it.
BEGIN;
DROP TABLE IF EXISTS repairs;
DELETE FROM _sqlx_migrations WHERE version = 130 AND description = 'repairs';
COMMIT;
