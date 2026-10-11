-- Writes the repaired rows (CSV table,key,workspace,data on stdin) in one transaction. Items
-- go at their workspace's next stag, so open clients and the server's caches take them again;
-- versions in the history (item_log, keyed by workspace and ktag) are written in place.
\set ON_ERROR_STOP on
BEGIN;
CREATE TEMP TABLE fix (tbl text NOT NULL, key text NOT NULL, workspace_id uuid NOT NULL, data text NOT NULL) ON COMMIT DROP;
\copy fix FROM pstdin WITH (FORMAT csv)
WITH items_fix AS (SELECT key::uuid AS item_id, workspace_id, data FROM fix WHERE tbl = 'items'),
     counts AS (SELECT workspace_id, count(*) AS n FROM items_fix GROUP BY workspace_id),
     bumped AS (
         UPDATE workspaces w SET last_stag = w.last_stag + c.n
         FROM counts c WHERE w.workspace_id = c.workspace_id
         RETURNING w.workspace_id, w.last_stag - c.n AS base),
     numbered AS (SELECT f.*, row_number() OVER (PARTITION BY f.workspace_id ORDER BY f.item_id) AS k FROM items_fix f)
UPDATE items i SET data = n.data, stag = b.base + n.k
FROM numbered n JOIN bumped b USING (workspace_id)
WHERE i.item_id = n.item_id;
UPDATE item_log l SET data = f.data
FROM fix f
WHERE f.tbl = 'item_log' AND l.workspace_id = f.workspace_id AND l.ktag = f.key::bigint;
COMMIT;
