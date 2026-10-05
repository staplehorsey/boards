-- A free workspace may create a number of board objects each month: counting
-- them (billing::limits) looks at the objects created since the month began.
CREATE INDEX items_objects_created ON items (workspace_id, created) WHERE item_type = 'object';
