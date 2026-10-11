-- The items, and the versions in their history (item_log, for the time machine), that may have
-- a sort key written as a keyword, one JSON object per line.
SELECT json_build_object('table', 'items', 'key', item_id, 'workspace', workspace_id, 'data', data)
FROM items
WHERE data LIKE '%"~:%/"%'
UNION ALL
SELECT json_build_object('table', 'item_log', 'key', ktag, 'workspace', workspace_id, 'data', data)
FROM item_log
WHERE data LIKE '%"~:%/"%';
