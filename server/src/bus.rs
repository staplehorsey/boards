//! Live updates across server processes (`HUB_BUS=postgres`): several
//! processes behind a load balancer share one database, and each one's hub
//! hears what the others publish through Postgres `LISTEN/NOTIFY` on the
//! channel `boards_hub`.
//!
//! - Item changes are notified inside the write's transaction, so Postgres
//!   delivers them when it commits, in commit order — which is stag order,
//!   the workspace's writes being serial. Every process, the writer's too,
//!   publishes them as they come from its listener: all clients hear a
//!   workspace's changes in the same order.
//! - Everything else (account and voting events, connections leaving,
//!   presence batches, once a tick) is published at once where it happens,
//!   and sent to the others, which skip their own.
//! - A notification carries at most `INLINE_MAX` bytes; a larger event goes
//!   into `hub_events` and the notification carries its id. Rows are
//!   forgotten after `KEEP`.
//! - A process whose listener lost its connection may have missed events: when
//!   it is back, every connection on it is told to resync.

use std::sync::Arc;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use sqlx::postgres::PgListener;
use sqlx::PgPool;
use tokio::sync::mpsc;
use uuid::Uuid;

use crate::error::ApiResult;
use crate::hub::{Event, Hub};

pub const CHANNEL: &str = "boards_hub";
/// The largest notification sent as it is (Postgres takes up to 8,000 bytes).
const INLINE_MAX: usize = 7800;
/// How long an event kept in `hub_events` is kept.
const KEEP: &str = "5 minutes";
/// At most this many notifications in one statement.
const BATCH: usize = 200;

/// An event as it crosses: from process `n`, for room `k`, with its lineage;
/// `i`: the sender delivers it from its listener too (item changes).
#[derive(Serialize, Deserialize)]
struct Wire {
    n: Uuid,
    k: Uuid,
    #[serde(default)]
    i: bool,
    e: Event,
    #[serde(default)]
    l: Vec<Vec<Uuid>>,
}

/// What every notification has: who sent it, whether the sender delivers it
/// too, and (for a large event) where it is kept.
#[derive(Deserialize)]
struct Head {
    n: Uuid,
    #[serde(default)]
    i: bool,
    #[serde(default)]
    r: Option<i64>,
}

/// This process's end of the bus.
#[derive(Clone)]
pub struct Bus {
    pub node: Uuid,
    out: mpsc::UnboundedSender<String>,
}

impl Bus {
    /// Sends `event` for room `key` to the other processes.
    pub fn send(&self, key: Uuid, event: &Event, lineage: &[Vec<Uuid>]) {
        if let Ok(text) = serde_json::to_string(&WireRef { n: self.node, k: key, i: false, e: event, l: lineage }) {
            let _ = self.out.send(text);
        }
    }

    /// Notifies `event` for room `key` in the transaction `tx` (it is sent when
    /// the transaction commits, in commit order), for every process, this one
    /// included.
    pub async fn notify_in(&self, tx: &mut sqlx::PgConnection, key: Uuid, event: &Event, lineage: &[Vec<Uuid>]) -> ApiResult<()> {
        let text = serde_json::to_string(&WireRef { n: self.node, k: key, i: true, e: event, l: lineage }).map_err(|e| crate::error::ApiError::Internal(e.into()))?;
        notify_one(&mut *tx, self.node, true, text).await
    }
}

#[derive(Serialize)]
struct WireRef<'a> {
    n: Uuid,
    k: Uuid,
    i: bool,
    e: &'a Event,
    l: &'a [Vec<Uuid>],
}

async fn notify_one(db: &mut sqlx::PgConnection, node: Uuid, i: bool, text: String) -> ApiResult<()> {
    if text.len() <= INLINE_MAX {
        sqlx::query("SELECT pg_notify($1, $2)").bind(CHANNEL).bind(text).execute(&mut *db).await?;
    } else {
        sqlx::query(
            "WITH e AS (INSERT INTO hub_events (payload) VALUES ($2) RETURNING id)
             SELECT pg_notify($1, json_build_object('n', $3::uuid, 'i', $4::bool, 'r', e.id)::text) FROM e",
        )
        .bind(CHANNEL)
        .bind(text)
        .bind(node)
        .bind(i)
        .execute(&mut *db)
        .await?;
    }
    Ok(())
}

/// Starts this process's bus: the listener (publishing what comes into
/// `hub`) and the sender. Answers once it listens.
pub async fn start(hub: Arc<Hub>, db: PgPool) -> anyhow::Result<Bus> {
    let node = Uuid::new_v4();
    let (out, mut rx) = mpsc::unbounded_channel::<String>();
    let mut listener = PgListener::connect_with(&db).await?;
    listener.listen(CHANNEL).await?;

    // Sending: in order, several notifications to a statement when they queue up.
    let send_db = db.clone();
    tokio::spawn(async move {
        let mut pending = Vec::with_capacity(BATCH);
        while rx.recv_many(&mut pending, BATCH).await > 0 {
            let (small, large): (Vec<String>, Vec<String>) = pending.drain(..).partition(|t| t.len() <= INLINE_MAX);
            // (A large one goes after the small ones queued with it: order
            // between events of one process matters within a kind, and both
            // kinds keep theirs.)
            if !small.is_empty() {
                if let Err(e) = sqlx::query("SELECT pg_notify($1, t) FROM unnest($2::text[]) WITH ORDINALITY AS u(t, o) ORDER BY o")
                    .bind(CHANNEL)
                    .bind(&small)
                    .execute(&send_db)
                    .await
                {
                    tracing::warn!(error = %e, "bus: notify failed");
                }
            }
            for text in large {
                match send_db.acquire().await {
                    Ok(mut c) => {
                        if let Err(e) = notify_one(&mut c, node, false, text).await {
                            tracing::warn!(error = %e, "bus: notify failed");
                        }
                    }
                    Err(e) => tracing::warn!(error = %e, "bus: notify failed"),
                }
            }
        }
    });

    // Forgetting old large events.
    let purge_db = db.clone();
    tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_secs(60)).await;
            let _ = sqlx::query(&format!("DELETE FROM hub_events WHERE created < now() - interval '{KEEP}'")).execute(&purge_db).await;
        }
    });

    // Listening.
    tokio::spawn(async move {
        let mut lost = false;
        loop {
            match listener.try_recv().await {
                Ok(Some(n)) => {
                    if lost {
                        // Back after losing the connection: what was sent meanwhile is gone.
                        lost = false;
                        hub.resync_all();
                    }
                    let payload = n.payload();
                    let Ok(head) = serde_json::from_str::<Head>(payload) else { continue };
                    if head.n == node && !head.i {
                        continue;
                    }
                    let wire = match head.r {
                        None => serde_json::from_str::<Wire>(payload).ok(),
                        Some(id) => match sqlx::query_scalar::<_, String>("SELECT payload FROM hub_events WHERE id = $1").bind(id).fetch_optional(&db).await {
                            Ok(Some(text)) => serde_json::from_str::<Wire>(&text).ok(),
                            _ => None,
                        },
                    };
                    match wire {
                        Some(w) => hub.deliver(w.k, w.e, w.l),
                        None => tracing::warn!("bus: an event could not be read"),
                    }
                }
                // The connection was lost: try_recv reconnects on the next call.
                Ok(None) => lost = true,
                Err(e) => {
                    tracing::warn!(error = %e, "bus: listening failed");
                    lost = true;
                    tokio::time::sleep(Duration::from_millis(500)).await;
                }
            }
        }
    });
    Ok(Bus { node, out })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::hub::Event;

    /// Two processes' hubs on one database: what one publishes, the other
    /// hears, small or large; item changes notified in a transaction are
    /// heard by both, in commit order, once committed, never if rolled back.
    /// Needs a database (DATABASE_URL, migrated); skipped without one.
    #[tokio::test]
    async fn two_hubs_hear_each_other() {
        let Ok(url) = std::env::var("DATABASE_URL") else { return };
        let db = PgPool::connect(&url).await.unwrap();
        let (a, b) = (Arc::new(Hub::default()), Arc::new(Hub::default()));
        a.set_bus(start(a.clone(), db.clone()).await.unwrap());
        b.set_bus(start(b.clone(), db.clone()).await.unwrap());
        let room = Uuid::new_v4();
        let (mut on_a, mut on_b) = (a.subscribe(room, false), b.subscribe(room, false));
        async fn next(sub: &mut crate::hub::Subscription) -> Arc<crate::hub::Published> {
            tokio::time::timeout(Duration::from_secs(5), sub.events.recv()).await.expect("an event").unwrap()
        }
        // Small, then too large for a notification.
        a.publish(room, Event::Account { event: "small".into(), workspace_id: None });
        let big = "x".repeat(20_000);
        a.publish(room, Event::Account { event: big.clone(), workspace_id: None });
        for expected in ["small", big.as_str()] {
            assert!(matches!(&next(&mut on_a).await.event, Event::Account { event, .. } if event == expected), "the publisher hears its own at once");
            assert!(matches!(&next(&mut on_b).await.event, Event::Account { event, .. } if event == expected), "the other hears it");
        }
        // Item changes: through the transaction, heard by both after the commit, in order.
        for stag in [1, 2] {
            let mut tx = db.begin().await.unwrap();
            a.bus().unwrap().notify_in(&mut tx, room, &Event::Items { stag, items: vec![], origin: None, board_id: None, moved: vec![] }, &[]).await.unwrap();
            tx.commit().await.unwrap();
        }
        let mut rolled = db.begin().await.unwrap();
        a.bus().unwrap().notify_in(&mut rolled, room, &Event::Items { stag: 99, items: vec![], origin: None, board_id: None, moved: vec![] }, &[]).await.unwrap();
        rolled.rollback().await.unwrap();
        for sub in [&mut on_a, &mut on_b] {
            for stag in [1, 2] {
                assert!(matches!(next(sub).await.event, Event::Items { stag: s, .. } if s == stag));
            }
            assert!(tokio::time::timeout(Duration::from_millis(500), sub.events.recv()).await.is_err(), "a rolled back write is never heard");
        }
    }
}
