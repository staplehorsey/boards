-- The items that may have a sort key written as a keyword, one JSON object per line.
SELECT json_build_object('item', item_id, 'workspace', workspace_id, 'data', data)
FROM items
WHERE data LIKE '%"~:%/"%';
