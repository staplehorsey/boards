-- The one-off repair that 0130's table recorded moved out of the server
-- (scripts/oneoff/2026-10-11-keyword-sort-keys/). 0130 stays as it was, since
-- databases that applied it check it; its table is no longer used.
DROP TABLE IF EXISTS repairs;
