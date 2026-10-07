//! Group commit: the writes to a workspace that arrive while one of its
//! writes is being committed wait, and are then committed together, in one
//! transaction, one after the other in the order they came (each takes its
//! own stags): one commit, one WAL flush and one hold of the workspace's stag
//! lock for all of them, instead of one each. Nothing waits on purpose: a
//! write that finds none ahead of it is committed at once, alone.
//!
//! What it guarantees:
//!
//! - A write is answered (the socket's `written`, the API's answer) only
//!   once the transaction holding it has committed (durably: Postgres's
//!   synchronous commit).
//! - A write that fails takes the transaction down, and with it everything
//!   in the batch: nothing of it is written. The others are then written one
//!   at a time, each in its own transaction, as without group commit. So no
//!   write is lost, or written in part, because of another's failure.
//! - A commit whose outcome is unknown (the connection broke) answers every
//!   write in it with an error: none is acknowledged, and the clients write
//!   them again (writes are upserts: writing one twice is harmless).
//! - A process that dies mid-batch has committed none of it, and answered
//!   none: the clients write it all again when they reconnect.
//!   `perf/crash-test.mjs` kills a server mid-batch and checks all three.
//!
//! `GROUP_COMMIT=off` writes each in its own transaction (items::write).

use std::collections::HashMap;
use std::sync::{Arc, Mutex, Weak};
use std::time::Duration;

use sqlx::PgPool;
use tokio::sync::{mpsc, oneshot};
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};
use crate::hub::Hub;
use crate::items::{Item, ItemWrite};

/// At most this many writes in one transaction.
const MAX_BATCH: usize = 64;
/// A workspace's committer stops after this long without a write.
const IDLE: Duration = Duration::from_secs(30);

struct Job {
    user: Uuid,
    items: Vec<ItemWrite>,
    origin: Option<Uuid>,
    reply: oneshot::Sender<ApiResult<Vec<Item>>>,
}

type Queues = Arc<Mutex<HashMap<Uuid, mpsc::UnboundedSender<Job>>>>;

/// The writes waiting, per workspace, and a task per workspace committing them.
pub struct Committer {
    db: PgPool,
    hub: Weak<Hub>,
    queues: Queues,
}

impl Committer {
    pub fn new(db: PgPool, hub: &Arc<Hub>) -> Committer {
        Committer { db, hub: Arc::downgrade(hub), queues: Default::default() }
    }

    /// Writes `items` (checked, one version of each) into `workspace`: the
    /// stored items once committed.
    pub async fn write(&self, workspace: Uuid, user: Uuid, items: Vec<ItemWrite>, origin: Option<Uuid>) -> ApiResult<Vec<Item>> {
        let (reply, answer) = oneshot::channel();
        {
            let mut queues = self.queues.lock().unwrap();
            let queue = queues.entry(workspace).or_insert_with(|| {
                let (tx, rx) = mpsc::unbounded_channel();
                tokio::spawn(run(self.db.clone(), self.hub.clone(), self.queues.clone(), workspace, rx));
                tx
            });
            if queue.send(Job { user, items, origin, reply }).is_err() {
                queues.remove(&workspace);
                return Err(ApiError::Internal(anyhow::anyhow!("the workspace's writes stopped; nothing was written")));
            }
        }
        answer.await.map_err(|_| ApiError::Internal(anyhow::anyhow!("the write was not committed")))?
    }
}

/// A workspace's committer: takes what waits (up to `MAX_BATCH`), commits it.
async fn run(db: PgPool, hub: Weak<Hub>, queues: Queues, workspace: Uuid, mut rx: mpsc::UnboundedReceiver<Job>) {
    loop {
        let first = match tokio::time::timeout(IDLE, rx.recv()).await {
            Ok(Some(job)) => job,
            Ok(None) => return,
            Err(_) => {
                // Idle: it goes, unless a write came meanwhile (writes come
                // in under the lock: none is left behind).
                let mut queues = queues.lock().unwrap();
                match rx.try_recv() {
                    Ok(job) => job,
                    Err(_) => {
                        queues.remove(&workspace);
                        return;
                    }
                }
            }
        };
        let mut jobs = vec![first];
        while jobs.len() < MAX_BATCH {
            match rx.try_recv() {
                Ok(job) => jobs.push(job),
                Err(_) => break,
            }
        }
        let Some(hub) = hub.upgrade() else { return };
        if jobs.len() == 1 {
            let job = jobs.pop().unwrap();
            one(&db, &hub, workspace, job).await;
        } else {
            together(&db, &hub, workspace, jobs).await;
        }
    }
}

/// One write, in its own transaction.
async fn one(db: &PgPool, hub: &Hub, workspace: Uuid, job: Job) {
    let written = async {
        let mut tx = db.begin().await?;
        let mut applied = crate::items::apply(&mut tx, hub, workspace, job.user, job.items, job.origin).await?;
        tx.commit().await?;
        applied.publish(hub, workspace);
        Ok(applied)
    }
    .await;
    match written {
        Ok(applied) => {
            let _ = job.reply.send(Ok(applied.out.clone()));
            applied.notify(db, hub, workspace, job.user).await;
        }
        Err(e) => {
            let _ = job.reply.send(Err(e));
        }
    }
}

/// Several writes in one transaction; if one fails, each in its own.
async fn together(db: &PgPool, hub: &Hub, workspace: Uuid, jobs: Vec<Job>) {
    let mut tx = match db.begin().await {
        Ok(tx) => tx,
        Err(e) => {
            for job in jobs {
                let _ = job.reply.send(Err(ApiError::Internal(anyhow::anyhow!("nothing was written: {e}"))));
            }
            return;
        }
    };
    let mut applied = Vec::with_capacity(jobs.len());
    for job in &jobs {
        match crate::items::apply(&mut tx, hub, workspace, job.user, job.items.clone(), job.origin).await {
            Ok(a) => applied.push(a),
            Err(_) => break,
        }
    }
    if applied.len() < jobs.len() {
        // One failed: nothing of the batch is written (the transaction is
        // rolled back); each is written alone, the one that failed answering
        // its own error.
        drop(applied);
        let _ = tx.rollback().await;
        tracing::debug!(writes = jobs.len(), %workspace, "a write failed: each alone");
        for job in jobs {
            one(db, hub, workspace, job).await;
        }
        return;
    }
    if let Err(e) = tx.commit().await {
        // Committed or not, it can't be known: none is acknowledged.
        for job in jobs {
            let _ = job.reply.send(Err(ApiError::Internal(anyhow::anyhow!("the commit failed, the write may not have been made: {e}"))));
        }
        return;
    }
    tracing::debug!(writes = jobs.len(), %workspace, "committed together");
    for a in &mut applied {
        a.publish(hub, workspace);
    }
    let mut after = Vec::with_capacity(jobs.len());
    for (job, a) in jobs.into_iter().zip(applied) {
        let _ = job.reply.send(Ok(a.out.clone()));
        after.push((job.user, a));
    }
    for (user, a) in after {
        a.notify(db, hub, workspace, user).await;
    }
}
