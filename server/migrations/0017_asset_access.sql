-- What an uploaded file belongs to, so reading it follows the access to that
-- board, doc or item (as in a drive): `item_id` is the item it was uploaded
-- into (null for workspace-level files such as emojis, which any member of the
-- workspace may read), `link_access` lets anyone with the address read it, signed
-- in or not. Files that existed before have no item: the workspace's members read them.
ALTER TABLE assets
    ADD COLUMN item_id     uuid,
    ADD COLUMN link_access boolean NOT NULL DEFAULT false;
CREATE INDEX assets_item ON assets (item_id) WHERE item_id IS NOT NULL;
