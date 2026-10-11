//! One-time repairs of stored data, run at start and recorded in `repairs` once done.

use sqlx::PgPool;
use uuid::Uuid;

/// Sort keys the server wrote as keywords (`"~:4/srv1/"`, before transit::is_keyword) are written
/// as the strings they are, each repaired item at its workspace's next stag so open clients and
/// caches take it again.
async fn keyword_keys(db: &PgPool) -> anyhow::Result<usize> {
    let rows: Vec<(Uuid, Uuid, String)> =
        sqlx::query_as("SELECT item_id, workspace_id, data FROM items WHERE data LIKE '%\"~:%/\"%'")
            .fetch_all(db)
            .await?;
    let mut fixed = 0;
    for (item, workspace, data) in rows {
        let Some(repaired) = crate::transit::repair_keyword_keys(&data) else { continue };
        sqlx::query(
            "WITH s AS (UPDATE workspaces SET last_stag = last_stag + 1 WHERE workspace_id = $2 RETURNING last_stag)
             UPDATE items SET data = $3, stag = s.last_stag FROM s WHERE item_id = $1",
        )
        .bind(item)
        .bind(workspace)
        .bind(&repaired)
        .execute(db)
        .await?;
        fixed += 1;
    }
    Ok(fixed)
}

pub async fn run(db: &PgPool) -> anyhow::Result<()> {
    let done: Option<String> = sqlx::query_scalar("SELECT name FROM repairs WHERE name = 'keyword-sort-keys'").fetch_optional(db).await?;
    if done.is_none() {
        let fixed = keyword_keys(db).await?;
        sqlx::query("INSERT INTO repairs (name) VALUES ('keyword-sort-keys') ON CONFLICT DO NOTHING").execute(db).await?;
        tracing::info!(fixed, "repaired sort keys stored as keywords");
    }
    Ok(())
}
