//! What a workspace's members may do with an item, set on the item: the share
//! menu's "Workspace members" (in a member's private section) and "Workspace
//! editors" / "Workspace viewers" (elsewhere), the original's per-item
//! workspace access (`item_member_access`, migration 0110).
//!
//! The nearest item up the tree with a setting decides, for its editors
//! (`editors`: none, view, comment or edit) or its viewers and commenters
//! (`viewers`: none or view), never above their workspace role. Without one,
//! the workspace's roles and sections do (teams.rs, private_sections.rs).
//! In someone's private section (or a private team's a member isn't in) a
//! setting opens the item to the workspace's members; anywhere it may close
//! it. The owner of a private section, and admins where they see the item
//! anyway, keep their access, so a setting can always be undone.
//!
//! Every path that reads or writes items asks here: `access` (sharing.rs's
//! require_item, so the API, MCP and history), `hidden_items` (the lists,
//! MCP, notifications, exports, favorites), `hidden_among` (sync, folder
//! listings, writes) and `Ctx::access` (the live socket's fan-out, ws.rs).

use std::collections::{HashMap, HashSet};

use sqlx::PgPool;
use uuid::Uuid;

use crate::error::ApiResult;
use crate::workspaces::{self as ws, Role};

/// A level a setting gives, as a role (None: no access).
fn level(s: &str) -> Option<Role> {
    match s {
        "view" => Some(Role::Viewer),
        "comment" => Some(Role::Commenter),
        "edit" => Some(Role::Member),
        _ => None,
    }
}

pub fn valid_editors(s: &str) -> bool {
    matches!(s, "none" | "view" | "comment" | "edit")
}

pub fn valid_viewers(s: &str) -> bool {
    matches!(s, "none" | "view")
}

/// The settings of a workspace: item -> (editors, viewers).
pub async fn rows(db: &PgPool, workspace: Uuid) -> ApiResult<HashMap<Uuid, (String, String)>> {
    let rows: Vec<(Uuid, String, String)> =
        sqlx::query_as("SELECT item_id, editors, viewers FROM item_member_access WHERE workspace_id = $1")
            .bind(workspace)
            .fetch_all(db)
            .await?;
    Ok(rows.into_iter().map(|(i, e, v)| (i, (e, v))).collect())
}

/// What decides a member's access in a workspace.
#[derive(Clone, Debug, Default)]
pub struct Ctx {
    /// Their workspace role (None: not a member).
    pub role: Option<Role>,
    pub rows: HashMap<Uuid, (String, String)>,
    /// The sections hidden from them (private teams they aren't in, others' private sections).
    pub hidden: HashSet<Uuid>,
    /// The team sections where they may only read.
    pub read_only: HashSet<Uuid>,
    /// Their own private sections.
    pub mine: HashSet<Uuid>,
}

impl Ctx {
    pub async fn load(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<Ctx> {
        let role = ws::role(db, workspace, user).await?;
        let rows = rows(db, workspace).await?;
        let hidden = crate::teams::hidden_roots(db, workspace, user).await?;
        let read_only = crate::teams::read_only_roots(db, workspace, user).await?;
        let mine: Vec<Uuid> = sqlx::query_scalar("SELECT section_id FROM private_sections WHERE workspace_id = $1 AND user_id = $2")
            .bind(workspace)
            .bind(user)
            .fetch_all(db)
            .await?;
        Ok(Ctx { role, rows, hidden, read_only, mine: mine.into_iter().collect() })
    }

    pub fn has_rows(&self) -> bool {
        !self.rows.is_empty()
    }

    /// The access to what has `lineage` (it and its ancestors, nearest first).
    pub fn access(&self, lineage: &[Uuid]) -> Option<Role> {
        let role = self.role?;
        let base = if lineage.iter().any(|a| self.hidden.contains(a)) {
            None
        } else if lineage.iter().any(|a| self.read_only.contains(a)) {
            Some(role.min(Role::Viewer))
        } else {
            Some(role)
        };
        let Some((editors, viewers)) = lineage.iter().find_map(|a| self.rows.get(a)) else { return base };
        // Its owner's own, and an admin's where they see it anyway.
        if lineage.iter().any(|a| self.mine.contains(a)) || (role >= Role::Admin && base.is_some()) {
            return base;
        }
        let set = if role >= Role::Member { level(editors) } else { level(viewers).map(|l| l.min(Role::Viewer)) }?;
        Some(match base {
            Some(b) => b.min(set),
            None => role.min(set),
        })
    }
}

/// `user`'s access to `item` as a member of its workspace (None: none).
pub async fn access(db: &PgPool, workspace: Uuid, user: Uuid, item: Uuid) -> ApiResult<Option<Role>> {
    let ctx = Ctx::load(db, workspace, user).await?;
    if ctx.role.is_none() {
        return Ok(None);
    }
    let lineage = crate::sharing::lineage(db, item).await?;
    Ok(ctx.access(&lineage))
}

/// The ids of the items `user` may not see in `workspace`.
pub async fn hidden_items(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<HashSet<Uuid>> {
    let ctx = Ctx::load(db, workspace, user).await?;
    hidden_items_in(db, &ctx).await
}

pub async fn hidden_items_in(db: &PgPool, ctx: &Ctx) -> ApiResult<HashSet<Uuid>> {
    let mut roots: Vec<Uuid> = ctx.hidden.iter().copied().collect();
    roots.extend(ctx.rows.keys().copied());
    if roots.is_empty() {
        return Ok(HashSet::new());
    }
    // Everything under the roots, with its parent: each item takes the decision
    // of the nearest root up its tree.
    let tree: Vec<(Uuid, Option<Uuid>)> = sqlx::query_as(
        "WITH RECURSIVE down(item_id, parent_id, workspace_id, depth) AS (
             SELECT item_id, parent_id, workspace_id, 0 FROM items WHERE item_id = ANY($1)
             UNION
             SELECT i.item_id, i.parent_id, i.workspace_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id AND i.workspace_id = down.workspace_id WHERE down.depth < 64)
         SELECT DISTINCT item_id, parent_id FROM down",
    )
    .bind(&roots)
    .fetch_all(db)
    .await?;
    let parent: HashMap<Uuid, Option<Uuid>> = tree.iter().copied().collect();
    let row_lineages = crate::sharing::lineages(db, &ctx.rows.keys().copied().collect::<Vec<_>>()).await?;
    let mut decided: HashMap<Uuid, bool> = HashMap::new();
    for r in &ctx.hidden {
        decided.insert(*r, true);
    }
    for (r, lineage) in &row_lineages {
        decided.insert(*r, ctx.access(lineage).is_none());
    }
    let mut out = HashSet::new();
    for (id, _) in &tree {
        let mut path = vec![];
        let mut at = Some(*id);
        let hidden = loop {
            let Some(a) = at else { break false };
            if let Some(d) = decided.get(&a) {
                break *d;
            }
            path.push(a);
            at = parent.get(&a).copied().flatten().filter(|p| parent.contains_key(p));
        };
        for p in path {
            decided.insert(p, hidden);
        }
        if hidden {
            out.insert(*id);
        }
    }
    Ok(out)
}

/// Which of `ids` (items of `workspace`) `user` may not see.
pub async fn hidden_among(db: &PgPool, ctx: &Ctx, ids: &[Uuid]) -> ApiResult<HashSet<Uuid>> {
    if ids.is_empty() {
        return Ok(HashSet::new());
    }
    let lineages = crate::sharing::lineages(db, ids).await?;
    Ok(ids.iter().filter(|id| lineages.get(id).map_or(false, |l| ctx.access(l).is_none())).copied().collect())
}

/// The members of `workspace` who may see `item` when a setting decides for it
/// (None when none does: the sections' rules apply, teams.rs).
pub async fn audience(db: &PgPool, item: Uuid, lineage: &[Uuid]) -> ApiResult<Option<HashSet<Uuid>>> {
    let any: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM item_member_access WHERE item_id = ANY($1))")
        .bind(lineage)
        .fetch_one(db)
        .await?;
    if !any {
        return Ok(None);
    }
    let workspace: Uuid = sqlx::query_scalar("SELECT workspace_id FROM items WHERE item_id = $1").bind(item).fetch_one(db).await?;
    let mut out = HashSet::new();
    for m in members(db, workspace).await? {
        if Ctx::load(db, workspace, m).await?.access(lineage).is_some() {
            out.insert(m);
        }
    }
    Ok(Some(out))
}

async fn members(db: &PgPool, workspace: Uuid) -> ApiResult<Vec<Uuid>> {
    Ok(sqlx::query_scalar("SELECT user_id FROM members WHERE workspace_id = $1").bind(workspace).fetch_all(db).await?)
}

/// Each member's access to `item` (for telling those whose access changes).
pub async fn accesses(db: &PgPool, workspace: Uuid, item: Uuid) -> ApiResult<HashMap<Uuid, Option<Role>>> {
    let lineage = crate::sharing::lineage(db, item).await?;
    let mut out = HashMap::new();
    for m in members(db, workspace).await? {
        out.insert(m, Ctx::load(db, workspace, m).await?.access(&lineage));
    }
    Ok(out)
}

/// For the app: `user`'s access to each item of `workspace` with a setting
/// ("none", "view", "comment" or "edit"); what is under one has the access
/// of the nearest (and what is under none, the user's role).
pub async fn map(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<HashMap<Uuid, &'static str>> {
    let ctx = Ctx::load(db, workspace, user).await?;
    if !ctx.has_rows() || ctx.role.is_none() {
        return Ok(HashMap::new());
    }
    let lineages = crate::sharing::lineages(db, &ctx.rows.keys().copied().collect::<Vec<_>>()).await?;
    Ok(lineages.iter().map(|(id, l)| (*id, words(ctx.access(l)))).collect())
}

/// `access` as a level's words ("none", "view", "comment", "edit").
pub fn words(r: Option<Role>) -> &'static str {
    match r {
        None => "none",
        Some(Role::Viewer) => "view",
        Some(Role::Commenter) => "comment",
        Some(_) => "edit",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ctx(role: Role) -> Ctx {
        Ctx { role: Some(role), ..Default::default() }
    }

    #[test]
    fn a_setting_closes_and_opens() {
        let (s, f, b) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut c = ctx(Role::Member);
        assert_eq!(c.access(&[b, f, s]), Some(Role::Member));
        c.rows.insert(f, ("none".into(), "none".into()));
        assert_eq!(c.access(&[b, f, s]), None, "editors with no access");
        c.rows.insert(b, ("view".into(), "none".into()));
        assert_eq!(c.access(&[b, f, s]), Some(Role::Viewer), "the nearest decides");
        // Someone else's private section: hidden, unless a setting opens it.
        let mut o = ctx(Role::Member);
        o.hidden.insert(s);
        assert_eq!(o.access(&[b, f, s]), None);
        o.rows.insert(f, ("comment".into(), "view".into()));
        assert_eq!(o.access(&[b, f, s]), Some(Role::Commenter));
        // A viewer: at most view, never above their role.
        let mut v = ctx(Role::Viewer);
        v.hidden.insert(s);
        v.rows.insert(f, ("edit".into(), "view".into()));
        assert_eq!(v.access(&[b, f, s]), Some(Role::Viewer));
        // The owner of the private section, and an admin where they see it, keep theirs.
        let mut me = ctx(Role::Member);
        me.mine.insert(s);
        me.rows.insert(f, ("none".into(), "none".into()));
        assert_eq!(me.access(&[b, f, s]), Some(Role::Member));
        let mut a = ctx(Role::Admin);
        a.rows.insert(f, ("none".into(), "none".into()));
        assert_eq!(a.access(&[b, f, s]), Some(Role::Admin));
        // A read-only team section stays read-only.
        let mut t = ctx(Role::Member);
        t.read_only.insert(s);
        t.rows.insert(f, ("edit".into(), "view".into()));
        assert_eq!(t.access(&[b, f, s]), Some(Role::Viewer));
    }
}
