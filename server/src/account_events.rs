//! Account events: what the client's account.state.events (the original's
//! watch-account-events) hears over the live socket, so changes made
//! elsewhere (another browser, an admin, Stripe) show up without a reload.
//!
//! Every event is `{"type":"account","event":…,"workspace-id":…}`:
//!
//! - `user`: the user's own profile or settings (user channel).
//! - `workspaces`: the user's workspaces changed: joined, left, a role, a
//!   plan or a name (user channel).
//! - `members`: a workspace's members or their roles changed (workspace channel).
//! - `workspace`: a workspace's name, plan or status changed (workspace channel).
//!
//! The client answers each by reading `account.get-user` (and the members
//! for `members`) again.

use uuid::Uuid;

use crate::hub::{Event, Hub};
use crate::state::AppState;

fn event(kind: &str, workspace: Option<Uuid>) -> Event {
    Event::Account { event: kind.to_string(), workspace_id: workspace }
}

/// The user's own profile or settings changed.
pub fn user_changed(hub: &Hub, user: Uuid) {
    hub.publish(user, event("user", None));
}

/// Workspace `w` was renamed, deleted, suspended or changed plan: everyone in
/// it hears (connected to it, and in their account's workspace list).
pub async fn workspace_changed(st: &AppState, w: Uuid) {
    st.hub.publish(w, event("workspace", Some(w)));
    for u in member_ids(st, w).await {
        st.hub.publish(u, event("workspaces", Some(w)));
    }
}

/// Members joined, left or changed role in `w`; `users` are the ones
/// concerned, who learn of it in their account's workspace list too.
pub fn members_changed(hub: &Hub, w: Uuid, users: &[Uuid]) {
    // Teams bills its editors: the quantity follows (billing_plans.rs).
    crate::billing_plans::seats_changed(w);
    hub.publish(w, event("members", Some(w)));
    for u in users {
        hub.publish(*u, event("workspaces", Some(w)));
    }
}

async fn member_ids(st: &AppState, w: Uuid) -> Vec<Uuid> {
    sqlx::query_scalar("SELECT user_id FROM members WHERE workspace_id = $1")
        .bind(w)
        .fetch_all(&st.db)
        .await
        .unwrap_or_default()
}
