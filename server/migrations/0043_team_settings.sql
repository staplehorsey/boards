-- Team settings (the original's team.state.home and the team settings
-- modal): the board or doc a team opens on (its home tab), and the default
-- member role ("editor" or "viewer"): what people who join get, and what
-- workspace members outside an open team may do in its section. A team
-- member's role is now admin, member (editor) or viewer.
ALTER TABLE teams
    ADD COLUMN home_item_id        uuid,
    ADD COLUMN default_role        text NOT NULL DEFAULT 'editor' CHECK (default_role IN ('editor', 'viewer')),
    ADD COLUMN hide_home_tab_intro boolean NOT NULL DEFAULT false;
