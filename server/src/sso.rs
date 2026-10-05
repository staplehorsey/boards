//! Single sign-on providers and each workspace's sign-in settings.

use serde_json::{json, Value};
use uuid::Uuid;

use crate::config::AuthMode;
use crate::state::AppState;

/// The sign-in methods the sign-in page offers (for `/app-config`): password
/// sign-in, and the SSO buttons (of the workspace this host serves, or of
/// every workspace on a built-in server).
pub async fn methods(st: &AppState, workspace: Option<Uuid>) -> Value {
    if st.config.auth != AuthMode::Builtin {
        return json!({ "password": false, "sso": [] });
    }
    let rows: Vec<(Uuid, String, String)> = sqlx::query_as(
        "SELECT p.provider_id, p.kind, p.name FROM sso_providers p JOIN workspaces w USING (workspace_id)
         WHERE w.deleted IS NULL AND p.kind <> 'saml' AND ($1::uuid IS NULL OR p.workspace_id = $1) ORDER BY p.created",
    )
    .bind(workspace)
    .fetch_all(&st.db)
    .await
    .unwrap_or_default();
    json!({
        "password": true,
        "sso": rows.into_iter().map(|(id, kind, name)| json!({
            "provider-id": id, "kind": kind, "name": name, "url": format!("/auth/sso/{id}"),
        })).collect::<Vec<_>>(),
    })
}
