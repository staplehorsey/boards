//! Each member's private section in each workspace (the original's
//! `:private-section-id`): a section of the workspace's tree that only its
//! member sees, beside the workspace's shared section (`:shared-section-id`,
//! the one every member sees) and the teams' sections.
//!
//! It is hidden like a private team's section (`teams::hidden_roots`): from
//! the other members — admins too — in the sync, the live socket, item
//! reads and notifications. An admin reaches what is in it only by
//! offboarding a member who left.
//!
//! A member's section is made the first time their account is read after
//! joining (`ensure`, from `account.get-user`), and kept when they leave:
//! hidden from everyone until they come back.

use std::collections::HashMap;

use serde_json::json;
use sqlx::PgPool;
use uuid::Uuid;

use crate::error::ApiResult;
use crate::hub::Event;
use crate::items::{self, ItemWrite};
use crate::state::AppState;

/// The section's name, as the original shows it.
pub const NAME: &str = "Private";

/// SQL: the private sections in workspace $1 of people other than $2.
pub const OTHERS_SQL: &str = "SELECT section_id FROM private_sections WHERE workspace_id = $1 AND user_id <> $2";

/// Makes the private sections `user` doesn't have yet in their workspaces.
pub async fn ensure(st: &AppState, user: Uuid) -> ApiResult<()> {
    // Back in a workspace: a move of their files that was waiting is off.
    crate::offboarding::cancel_for_member(&st.db, user).await?;
    let missing: Vec<Uuid> = sqlx::query_scalar(
        "SELECT m.workspace_id FROM members m JOIN workspaces w USING (workspace_id)
         WHERE m.user_id = $1 AND w.deleted IS NULL
           AND NOT EXISTS (SELECT 1 FROM private_sections p WHERE p.workspace_id = m.workspace_id AND p.user_id = $1)",
    )
    .bind(user)
    .fetch_all(&st.db)
    .await?;
    for w in missing {
        create(st, w, user).await?;
    }
    Ok(())
}

async fn create(st: &AppState, w: Uuid, user: Uuid) -> ApiResult<()> {
    let section = Uuid::new_v4();
    // The row first: from now on the section is hidden from everyone else.
    let made = sqlx::query("INSERT INTO private_sections (workspace_id, user_id, section_id) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING")
        .bind(w)
        .bind(user)
        .bind(section)
        .execute(&st.db)
        .await?
        .rows_affected()
        > 0;
    if !made {
        return Ok(());
    }
    // Connected members read what is hidden from them again before they hear of the section.
    st.hub.publish(w, Event::Account { event: "teams".into(), workspace_id: Some(w) });
    let write = ItemWrite { restore: false,
        item_id: section,
        parent_id: Some(w),
        item_type: "section".into(),
        data: json!({ "name": NAME, "private?": true }).to_string(),
        title: NAME.to_string(),
        deleted: false,
    };
    if let Err(e) = items::write_unchecked(&st.db, &st.hub, w, user, vec![write], None).await {
        sqlx::query("DELETE FROM private_sections WHERE section_id = $1").bind(section).execute(&st.db).await?;
        return Err(e);
    }
    Ok(())
}

/// `user`'s private section in each of their workspaces.
pub async fn of_user(db: &PgPool, user: Uuid) -> ApiResult<HashMap<Uuid, Uuid>> {
    let rows: Vec<(Uuid, Uuid)> = sqlx::query_as("SELECT workspace_id, section_id FROM private_sections WHERE user_id = $1")
        .bind(user)
        .fetch_all(db)
        .await?;
    Ok(rows.into_iter().collect())
}

/// The workspace's shared section in each of `user`'s workspaces: the
/// section every member sees (not a team's, not a private one).
pub async fn shared_of_user(db: &PgPool, user: Uuid) -> ApiResult<HashMap<Uuid, Uuid>> {
    let rows: Vec<(Uuid, Uuid)> = sqlx::query_as(
        "SELECT DISTINCT ON (i.workspace_id) i.workspace_id, i.item_id FROM items i JOIN members m ON m.workspace_id = i.workspace_id
         WHERE m.user_id = $1 AND i.item_type = 'section' AND i.parent_id = i.workspace_id AND i.deleted IS NULL
           AND NOT EXISTS (SELECT 1 FROM teams t WHERE t.section_id = i.item_id)
           AND NOT EXISTS (SELECT 1 FROM private_sections p WHERE p.section_id = i.item_id)
         ORDER BY i.workspace_id, i.stag",
    )
    .bind(user)
    .fetch_all(db)
    .await?;
    Ok(rows.into_iter().collect())
}

/// Whose private section `item` lies in (with its lineage), if anyone's.
pub async fn owner_of(db: &PgPool, lineage: &[Uuid]) -> ApiResult<Option<Uuid>> {
    Ok(sqlx::query_scalar("SELECT user_id FROM private_sections WHERE section_id = ANY($1)")
        .bind(lineage)
        .fetch_optional(db)
        .await?)
}
