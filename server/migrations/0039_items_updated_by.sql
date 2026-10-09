-- Who last changed an item (the original's "modified by"): its writer, and
-- for a board or doc, whoever last changed what is on it (items::apply).
ALTER TABLE items ADD COLUMN updated_by uuid;
