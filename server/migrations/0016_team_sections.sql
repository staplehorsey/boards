-- Team sections: each team has a section in the workspace's item tree (its
-- boards live there), an icon and color, and may be private, in which case
-- only its members see the section and what is in it (teams.rs).
ALTER TABLE teams
    ADD COLUMN icon       text,
    ADD COLUMN color      text,
    ADD COLUMN private    boolean NOT NULL DEFAULT false,
    ADD COLUMN section_id uuid;

-- The teams that existed before get their section.
DO $$
DECLARE
    t record;
    sid uuid;
    next_stag bigint;
BEGIN
    FOR t IN SELECT team_id, workspace_id, name FROM teams WHERE section_id IS NULL ORDER BY created LOOP
        sid := md5(random()::text || t.team_id::text)::uuid;
        UPDATE workspaces SET last_stag = last_stag + 1 WHERE workspace_id = t.workspace_id RETURNING last_stag INTO next_stag;
        INSERT INTO items (item_id, workspace_id, parent_id, item_type, data, title, stag)
        VALUES (sid, t.workspace_id, t.workspace_id, 'section',
                json_build_object('name', t.name, 'team-id', t.team_id)::text, t.name, next_stag);
        UPDATE teams SET section_id = sid WHERE team_id = t.team_id;
    END LOOP;
END $$;
