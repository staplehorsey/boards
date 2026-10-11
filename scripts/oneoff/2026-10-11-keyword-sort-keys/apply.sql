-- Writes the repaired items (CSV item,workspace,data on stdin), each at its workspace's next
-- stag so open clients and the server's caches take it again. One transaction.
\set ON_ERROR_STOP on
BEGIN;
CREATE TEMP TABLE fix (item_id uuid PRIMARY KEY, workspace_id uuid NOT NULL, data text NOT NULL) ON COMMIT DROP;
\copy fix FROM pstdin WITH (FORMAT csv)
WITH counts AS (SELECT workspace_id, count(*) AS n FROM fix GROUP BY workspace_id),
     bumped AS (
         UPDATE workspaces w SET last_stag = w.last_stag + c.n
         FROM counts c WHERE w.workspace_id = c.workspace_id
         RETURNING w.workspace_id, w.last_stag - c.n AS base),
     numbered AS (SELECT f.*, row_number() OVER (PARTITION BY f.workspace_id ORDER BY f.item_id) AS k FROM fix f)
UPDATE items i SET data = n.data, stag = b.base + n.k
FROM numbered n JOIN bumped b USING (workspace_id)
WHERE i.item_id = n.item_id;
COMMIT;
