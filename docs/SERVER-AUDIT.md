# Server audit: what only holds in the happy path

Lane H found that doc sync looked right but lost concurrent edits, because the server kept
whole items (last writer wins) where the original merges diffs. This audit looks for more of
the same: rules only the client keeps, writes that can't be repeated safely, checks that a
race gets past, state one process keeps that a second process doesn't share, and history that
doesn't match what happened.

Each finding has a proof: a test that calls the server directly, bypassing the client. A proof
asserts what the server *should* do, so it fails while the finding is open and passes once it
is fixed. Proofs marked "held" check something that works, so it stays working.

| Proofs | Server it needs |
|---|---|
| `tests/server/audit.mjs` | `DEV_AUTH=1`, billing off, the AI stub (`AI_STUB_PORT`, `ANTHROPIC_BASE_URL`) |
| `tests/server/audit-billing.mjs` | `BILLING=on`, `STRIPE_SECRET_KEY=sk_test_standin STRIPE_WEBHOOK_SECRET=whsec_standin`, the AI stub |
| `tests/server/audit-processes.mjs` | two processes on one database, `HUB_BUS=postgres` (`BOARDS_URL`, `BOARDS_URL_2`) |
| `tests/server/audit-diff.mjs` | diff writes (lane H's branch, `worktree-agent-a6ba2ad43d2ad925a`) |

Results on 2026-10-08:
- **main + lane S:** 22 findings open, each with a proof that fails: E1–E9, I1, I2, R2, B1–B8, P1, P2.
- **lane H's branch:** 2 more open, D1 and D3.
- **From reading the code:** 4 more (R3, R4, M1, M2).
- **Held:** 5 (E10, I3, R1, P3, D2).

Severity:
- **high:** data leaves its owner, money or credits are lost, or one tenant reaches another.
- **medium:** a plan limit or rule can be bypassed, or data is lost in a race.
- **low:** a nuisance, or a narrow window.

## Status

Fixed (their proofs pass):
- **E1, E2, E3.** A socket on a shared item (guests, visitors) writes only items already inside it, to parents inside it, by what is stored (`ws.rs` `scoped`). The shared item itself keeps its place.
- **E4.** A write's parents must be the workspace or items of it (`items::check_parents`, in `apply`). Every tree walk and child list stays within one workspace:
  - `items::children`;
  - `sharing` `lineage`, `lineages`, `subtree`, `subtree_since`;
  - `teams` hidden sections and `within_roots`;
  - `loads` descendants;
  - the comment and task queries in `notifications` and `task_export`.
- **E6.** A comment's `:user-id` is set by the server: its first writer (`created_by`), or the writer for a new comment (`items::stamp_comment_authors`, `transit::set_top`).

- **B3.** A turn on the server's key reserves its credits before its first request (`ai_usage::reserve`). Under a per-workspace advisory lock, it reads what's used and bought on the locked connection and writes the request's usage row with the credits. The answer fills that row in; no answer, or a turn that never starts, deletes it (`refund`). Ideas work the same way.
- **B4.** A Stripe event is recorded as handled in the transaction that makes its change (`billing::handle_event`, `apply_event`, `ai_credits::grant_from_checkout` on the transaction); open pages hear of it after the commit.
- **E5.** A write can't put an item inside itself or inside something it holds (`items::check_parents`). The check walks up from each new parent using this write's moves first, then the stored lineage, and only for containers.
- **E7.** Only a comment's author changes what it says. Anyone else who may comment can resolve its thread (`:resolved`), react to it (`:reactions`) or delete it (`items::stamp_comment_authors`).
- **E8.** Sharing an item, unsharing it and changing its public access need the workspace role or a share given to the caller, never the public access itself (`sharing::require_manager`).
- **B1, B2.** Every way of becoming an editor checks the seats inside the transaction that adds the person, after locking the workspace's row (`billing::seat_guard`). That covers:
  - the invitation token, both by API and by link (`/invite/…`);
  - the inbox;
  - sign-up with an invitation;
  - SSO, both auto-accepted invitations and email domains;
  - joining by domain;
  - role changes and approved role requests;
  - promoting a guest.

  The audit only knew the first; the link, sign-up, SSO and role-request paths had no seat check at all. The inbox now uses the invitation's own role, so viewers are free there too.
- **B5, B6, B7.**
  - A file sent by its link counts against the plan's file size and storage by its real size (`assets::upload`).
  - A file in parts can't be bigger than it declared.
  - An import's files are checked against the storage limit before anything is kept.
- **B8.** A subscription event older than the last one applied to the workspace (Stripe's `created`, `workspaces.stripe_event_at`, migration 0038) changes nothing.
- **I1.** The chat panel names each turn (`turn-id`). The server claims the name in the chat when it saves the question, in one conditional update. The same turn sent again answers what it answered, or 409 `turn-running` while it runs, and never runs or charges twice (`ai_chat::replay`).
- **P1, P2.** With several processes (`HUB_BUS=postgres`), the rate limiter counts in Postgres for all of them: one upsert per attempt into `rate_limits` (migration 0100), with old windows forgotten. A single process counts in memory, as before.
- **E9.** `X-Forwarded-For` counts only from a proxy listed in `TRUSTED_PROXIES` (addresses or networks; none by default), and then its nearest hop that isn't a proxy. Otherwise the connection's address counts (`accounts::ClientIp`).
  - The image's entrypoint trusts loopback when it runs its own Caddy, and `deploy/platform.yml` trusts the private networks Caddy reaches the server from.
  - Tests that pretend to be several clients use `x-dev-client-ip`, which only `DEV_AUTH=1` servers read.

Still open: I2 and R2 (low; not in the fix list), and D1 and D3 (lane H).

## Summary

| Id | Finding | Severity | Proof |
|---|---|---|---|
| E1 | A guest editor takes any item of the workspace into the shared board (socket) | high | audit.mjs |
| E2 | A guest editor moves items out of the shared board, anywhere in the workspace | medium | audit.mjs |
| E3 | E1 for an anonymous visitor of an edit link | high | audit.mjs |
| E4 | Another workspace puts items in this workspace's boards (parent from another workspace) | high | audit.mjs |
| E5 | A move can make a cycle; the folders in it vanish | medium | audit.mjs |
| E6 | A member, or a commenter, writes a comment as someone else | high | audit.mjs |
| E7 | A member rewrites someone else's comment | medium | audit.mjs |
| E8 | Someone editing through a public link removes its password, or changes its access | medium | audit.mjs |
| E9 | Per-address limits trust `X-Forwarded-For` from anyone | medium | audit.mjs |
| E10 | held: viewers and commenters can't write more, by the API or the socket | | audit.mjs |
| B1 | Editor seats overrun when invitations are accepted at once | medium | audit-billing.mjs |
| B2 | A viewer's invitation can't be taken from the inbox when the editor seats are full | medium | audit-billing.mjs |
| B3 | AI turns at once spend past the credits (40 turns on 25 credits) | high | audit-billing.mjs |
| B4 | A Stripe event that fails once is never handled (marked done first) | high | audit-billing.mjs |
| B5 | Single-link uploads (`assets.presign`) ignore the storage limit | medium | audit-billing.mjs |
| B6 | A multi-part upload can be far bigger than it declared | medium | audit-billing.mjs |
| B7 | An import's files ignore the storage limit | medium | audit-billing.mjs |
| B8 | A late subscription event undoes a newer one (a cancelled plan is active again) | medium | audit-billing.mjs |
| I1 | An agent turn sent again runs again (objects and credits twice) | medium | audit.mjs |
| I2 | An invitation accepted again answers 404 | low | audit.mjs |
| I3 | held: an item written again notifies once | | audit.mjs |
| R1 | held: an invitation accepted twice at once makes one membership | | audit.mjs |
| R2 | Two turns at once in one saved chat: one is lost | low | audit.mjs |
| R3 | Offboarding moves the files of someone who has just come back | medium | code (offboarding.rs `run_move`) |
| R4 | A trial that ends during a write | low | code (billing `check_writable`) |
| P1 | Password tries on a public link are counted per process (20 with two) | medium | audit-processes.mjs |
| P2 | Visitor sessions per address are counted per process | medium | audit-processes.mjs |
| P3 | held: a write on one process reaches sockets on the other | | audit-processes.mjs |
| D1 | Two diffs of one item in one write: the first is dropped (lane H) | medium | audit-diff.mjs |
| D2 | held: history keeps the merged item, not the diff (lane H) | | audit-diff.mjs |
| D3 | A diff sent again undoes a newer change at the same key (lane H) | low | audit-diff.mjs |
| M1 | A "send now" mail can be sent twice | low | code (mail.rs `send_due`) |
| M2 | Smaller items | low | code |

## 1. Enforcement

The workspace role is checked on every write route: `items.sync`, the socket, MCP, the agent and
import (E10 holds). The rules below that the client keeps are not checked on the server.

### E1, E2, E3: a guest's or visitor's socket isn't confined to what was shared (high)

**Finding.** A socket opened on a shared item (`events.sub?item-id=…`, used by guests and by visitors of a public link) accepts a write if the item *or its new parent* lies inside the shared item (`ws.rs` `inside`).
- **E1:** a guest editor writes any item of the workspace, by its id, with the shared board as its parent. The item moves into the board, and the guest can now read it and everything in it.
- **E3:** the same works for an anonymous visitor of an edit link that lets visitors update.
- **E2:** the reverse also works. An item inside the shared board can be given any parent in the workspace, including boards the guest can't see.

Item ids are not secret: they appear in URLs, mentions, links and embeds. A doc that mentions a board is enough.

**Proof.** In `audit.mjs`:
- E1: Gus is a guest editor of "Shared". His socket write moves an object of the unshared board "Secret" into "Shared" (answered `written`).
- E2: Gus moves an object out of "Shared" into "Other".
- E3: a visitor's socket on a public edit link takes an object from "Other".

**Fix.** For a socket with a root, both the stored item (when it exists) and the new parent must lie inside the root. Move the check into `items::write` as a scope parameter, so every path that serves guests uses it.

### E4: a parent from another workspace (high)

**Finding.** A write doesn't check that `parent-id` is an item of the same workspace, or that it exists at all. Several reads then follow `parent_id` with no workspace filter:
- `items::children` (`items.list`, MCP `get_board`, the agent's `get_board`);
- `sharing::subtree` (a guest's load of a shared board).

So a member of workspace Y writes an object into their own workspace, with workspace X's board as its parent. The object then shows up in X's board for X's members, X's agent and X's guests. That is a way to plant content, or a prompt injection ("ignore your instructions…"), into another tenant's agent.

**Proof.** `audit.mjs` E4: Bob, in his own workspace, writes a sticky whose parent is Ann's board. Ann's `items.list` of the board lists it.

**Fix.** In `items::apply`, refuse a parent that isn't the workspace itself or an item of the workspace, with one query over the batch's parents. Also add `AND workspace_id = <the parent's>` to `children` and `subtree`.

### E5: cycles (medium)

**Finding.** A move isn't checked against the item's own descendants. A folder can be made a child of its own child: both drop out of the tree, along with everything under them. Lineage queries stop at depth 64, so the cycle also confuses the private-section and guest checks.

**Proof.** `audit.mjs` E5.

**Fix.** Refuse a parent whose lineage contains the item, by one recursive query for the batch's moved containers.

### E6, E7: comment authors and comment ownership (high, medium)

**Finding.** A comment's author is the `:user-id` in its data, which the client writes, and the server never checks it against the writer.
- **E6:** any member, or a commenter, can post as someone else, and notifications go out in that person's name.
- **E7:** members (role ≥ member) can rewrite anyone's comment. The client only lets you edit your own, and `check_writer` checks ownership only for commenters.

**Proof.** In `audit.mjs`:
- E6: Mia writes a comment whose author is Ann.
- E7: Mia rewrites Ann's comment.

**Fix.**
- A new comment's `:user-id` must be the writer's.
- An existing comment changes only by its author. The only exception is a deletion by an admin, if the original allows it.
- Check against the stored `created_by`, which an upsert never changes.

### E8: a public link's editors manage the link (medium)

**Finding.** A signed-in stranger who opens a public edit link gets editor access to the item through it. That passes `require_item(Member)` on `items.set-public-access` and `items.share`. So someone who was only given the link, and its password, can:
- take the password off;
- give everyone access;
- share the item onward by email.

**Proof.** `audit.mjs` E8: Zed opens a password-protected edit link with the password, then sets `password: null`.

**Fix.** Only the workspace's members (or the item's owner) may change public access and share. Access that comes from the public link itself doesn't count; editor shares should be decided case by case.

### E9: per-address limits trust any `X-Forwarded-For` (medium)

**Finding.** `ClientIp` takes the first `X-Forwarded-For` value whenever there is one. Behind Caddy that is the real address, but the default self-hosted setup publishes port 8080 directly (`docker-compose.yml`). There, any client claims a new address on each request, which defeats these limits:
- visitor sessions (30 an hour);
- sign-in attempts per address;
- OAuth client registration.

The existing `sharing-extras.mjs` does exactly this to get past the visitor limit.

**Proof.** `audit.mjs` E9: 35 visitor sessions from one client, each with a new `X-Forwarded-For`; all 35 are made.

**Fix.** A `TRUSTED_PROXIES` setting: use `X-Forwarded-For` only when the peer is a trusted proxy, otherwise the peer's address. The image's entrypoint sets it for its bundled Caddy.

### Checked and not findings

- **Locks:** a lock (`:locked` on an object) is a convenience that any editor can undo, in the original too. It isn't a permission, so the server doesn't need to keep it.
- **Object limits:** pricing has none (`check_object_limit` is a no-op on purpose).
- **Read-only trials:** `check_writable` is called on every write path (API, socket, MCP, agent, import).
- **Private teams:** `teams::check_writes` runs inside `items::write` for every path.
- **Restores** are ordinary writes and pass the same checks.

## 2. Idempotency and retries

| Retried | What happens |
|---|---|
| An item write | Safe: writes are upserts, and notifications compare with what was stored (I3 holds). A diff write is different: see D3. |
| A Stripe webhook | Repeats are skipped by event id (`stripe_events`), and credits by checkout session. But the event id is recorded *before* the event is handled and outside its transaction, so a failure loses the event forever (B4). |
| An invitation accept | The second answers 404, though the person is in (I2). |
| A credit purchase | Safe against repeats (unique `stripe_session`), but subject to B4. |
| An upload completion | Safe: a completed upload answers ok; parts are read again. |
| A mail send | Mails are claimed with `FOR UPDATE SKIP LOCKED` for 10 minutes and marked sent after delivery, so a crash in between sends again (at least once, accepted). The "send now" path can also claim a mail another sender holds (M1). |
| An agent turn | Runs again: the agent's objects and the turn's credits twice (I1). |

### B4: Stripe events marked done before they are handled (high)

**Finding.** `handle_event` inserts the event id first, autocommitted, and then applies the event. If applying fails (a database error, a deploy mid-request), the endpoint answers 500, Stripe retries, and the retry is skipped as a duplicate. A subscription change or a purchase of credits is then lost for good.

**Proof.** `audit-billing.mjs` B4: the first delivery fails (500); the second delivery of the same event answers 200 and adds nothing.

**Fix.** Insert the event id and apply the event in one transaction, so a failure rolls both back. Alternatively, record the event as done only after it succeeds.

### I1: an agent turn sent again runs again (medium)

**Finding.** `ai.chat` has no request id. A client that times out (turns take seconds to minutes) and sends again runs the turn twice: the tools write twice, and credits are spent twice.

**Proof.** `audit.mjs` I1: the same question twice, with the same `turn-id`, makes two stickies.

**Fix.** The client sends its turn id. The server keeps the ids of a chat's turns, and a repeat answers the stored result (or "still running").

### I2: an invitation accepted again (low)

**Proof.** `audit.mjs` I2. **Fix.** An accepted invitation, accepted again by the same person, answers its workspace.

## 3. Ordering and races

### B1: seats under concurrent accepts (medium)

**Finding.** `check_can_add` counts editors on the pool, then the accept inserts in its own transaction. Accepts at the same moment all see room.

**Proof.** `audit-billing.mjs` B1: six editor invitations accepted at once on a 3-seat trial leave 4 editors.

**Fix.** Count inside the accept's transaction, after `SELECT … FROM workspaces … FOR UPDATE`. Do the same for role changes, domain joins and SSO.

### B2: a viewer's invitation blocked by full editor seats (medium)

**Finding.** `account.accept-invitation` (the inbox) calls `check_can_add_member` whatever the invitation's role, so free roles are refused when the editor seats are full. The token route checks the role correctly.

**Proof.** `audit-billing.mjs` B2. **Fix.** Pass the invitation's role to `check_can_add`.

### B3: AI credits under concurrent turns (high)

**Finding.** `require_credits` reads what is left, and the turn's usage is recorded after the model answers. Turns at once all pass the check. On a 25-credit trial, 40 turns at once all ran (40 credits spent), and nothing bounds this but the number of requests.

**Proof.** `audit-billing.mjs` B3.

**Fix.** Reserve the turn's credit atomically before the first request:
- an `UPDATE` of a per-workspace, per-month counter, `… WHERE used + cost <= allowance + bought RETURNING`;
- or a per-workspace advisory lock around the check and the reservation.

Then settle the reservation against the recorded usage.

### B8: subscription events out of order (medium)

**Finding.** Stripe doesn't promise order. Each `customer.subscription.*` event overwrites the plan and status, so an update created before a cancellation but delivered after it makes the plan active again, unpaid.

**Proof.** `audit-billing.mjs` B8.

**Fix.** Keep the `created` time of the last subscription event applied per workspace, and ignore older ones. Better still, on any event, read the subscription from Stripe and apply its current state.

### R2: two turns at once in one saved chat (low)

**Finding.** A turn reads the chat's messages, appends, and saves the whole list. Two turns at once (two tabs) lose one.

**Proof.** `audit.mjs` R2. **Fix.** Append in SQL (`messages = messages || $new`), or lock the chat row for the read and the save.

### R3: offboarding while the person comes back (medium; from the code)

**Finding.** `offboarding::run_move` does three separate things:
1. checks that the person isn't a member again, on the pool;
2. writes the move in another transaction (`write_unchecked`);
3. marks the move done in its own.

If they rejoin between steps 1 and 2, their private files still move into the shared offboarding folder, where everyone sees them. A crash between steps 2 and 3 runs the move again later, making an empty "<name>'s files" folder.

**Fix.** Do the membership check, the move (`items::apply` in the same transaction) and the done mark in one transaction, after locking the person's membership row, or the absence of one with an advisory lock per workspace and person. Accepting an invitation takes the same lock.

### R4: a trial that ends during a write (low; from the code)

`check_writable` is read before the write, outside its transaction, so a write already under way when the trial ends goes in. The window is one write; accepted.

### Held

- **R1:** accepting one invitation twice at once makes one membership (`UPDATE … RETURNING` claims it).

## 4. Several processes (`HUB_BUS=postgres`)

**Shared and fine:**
- **Live updates:** item changes go through the bus in commit order (P3 holds).
- **Presence and account events** cross the bus.
- **AI confirmations** are in `ai_chats.pending`.
- **OAuth codes and grants** are in Postgres.
- **The mail queue** claims with `SKIP LOCKED`.
- **First loads** are cached per process, keyed by stag and by the caller's hidden sections, so a stale entry is never served.
- **Group commit** queues are per process; the workspace's row lock orders writes from both.
- **Usage counters** add up per process.

**Not shared:** the rate limiter (`accounts::Limiter`, in memory). With N processes behind a load balancer, every limit is N times higher. That covers:
- public-link password tries (10 per person, 100 per item);
- visitor sessions;
- sign-in attempts per address;
- 2FA and password changes;
- OAuth registration;
- reports;
- invitation resends;
- page snapshots.

### P1, P2 (medium)

**Proof.** `audit-processes.mjs`:
- P1: with two processes, 20 wrong passwords before the first 429, instead of 10.
- P2: 40 visitor sessions from one address, instead of 30.

**Fix.** When `HUB_BUS=postgres` (or always), keep the counts in Postgres: a `rate_limits (key, window_start, hits)` row updated with one upsert. Keep the in-memory limiter for single-process installs.

## 5. History and audit with diff writes and group commit

I read lane H's branch (`worktree-agent-a6ba2ad43d2ad925a`: `diff.rs`, `items::apply`) and ran the proofs against it.

**Right:**
- **Where the merge happens:** the diff is merged under the workspace's row lock at the top of `apply`, and what is written is the merged item.
- **History:** `item_log` logs the written rows, so it holds the merged item, not the diff (D2 holds).
- **Notifications** compare with the stored item from before the merge. Other clients hear the merged item, and the writer gets it back as `merged`.
- **Group commit** applies each write of a batch on its own, in order, in one transaction, so diffs from several people merge one after another.

### D1: two diffs of one item in one write (medium, lane H)

**Finding.** `write_unchecked` keeps one version of each item per write, "a later one wins". For whole items that's right; for diffs it throws the earlier diff away. Two keystrokes sent together lose the first.

**Proof.** `audit-diff.mjs` D1: the stored paragraph has the second character, not the first.

**Fix.** Keep every diff and apply them in order. Merge consecutive diffs of one item (applying a diff to a diff is the same map merge), or skip the dedup for diff writes.

### D3: a diff sent again undoes a newer change (low, lane H)

**Finding.** Group commit counts on retries being harmless ("writes are upserts"). A diff isn't: sent again after someone else changed the same key, it puts the old value back. This happens when the first answer was lost (a broken connection, an unknown commit outcome) and the client sends it again.

**Proof.** `audit-diff.mjs` D3.

**Fix.**
- Writes carry an id, and the server remembers recent ids per user for a few minutes and skips repeats.
- Or a diff carries each key's previous value, and a key whose stored value is no longer that one is left as it is.

## Smaller items (M1, M2; from the code)

- **M1: mail.** `send_due(only_to)`, the "send now" path for one address, claims rows whatever their `not_before`. So it can take a mail that another sender is delivering at that moment, and send it twice. **Fix:** respect the claim (`not_before <= now()`) in that path too.
- **M2: other small items.**
  - **Account lockout:** five wrong passwords lock any account for 15 minutes, which anyone can do to anyone. Accepted for now. Rate-limiting by address first would make it harder, once E9 is fixed.
  - **Delayed card payments:** a checkout paid by a delayed method (`payment_status: unpaid`, then `checkout.session.async_payment_succeeded`) never grants its credits. That event isn't handled.
  - **Invitations to current members:** an invitation taken by someone who is already a member is used up, and their role doesn't change.
  - **Unfinished uploads:** files declared but never uploaded count toward the storage limit until removed (`declared_size`), and parts of an upload never completed stay in storage.
