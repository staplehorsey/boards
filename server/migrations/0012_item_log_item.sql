-- A version of an item next to the others of the same item: the previous
-- version (items.list-log's `before`) and the versions retention removes.
CREATE INDEX item_log_item ON item_log (workspace_id, item_id, ktag DESC);
