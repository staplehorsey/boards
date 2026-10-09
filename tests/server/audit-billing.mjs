// Server audit (docs/SERVER-AUDIT.md), the proofs about plans and money:
// seat limits, the AI credit meter and the storage limit when several
// requests come at once or go around the usual path, and a Stripe webhook
// that fails once. Each proof asserts what the server should do; one that
// fails is a finding still open.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8854 node tests/server/audit-billing.mjs
//   (DEV_AUTH=1, BILLING=on, STRIPE_SECRET_KEY=sk_test_standin STRIPE_WEBHOOK_SECRET=whsec_standin,
//    ANTHROPIC_API_KEY=test-key ANTHROPIC_BASE_URL=http://127.0.0.1:8851)
import {createHmac} from 'node:crypto';
import http from 'node:http';
import {BASE, boardWrite, user, uuid} from './lib-api.mjs';
import {assert, proof, report, sharedSection} from './audit-lib.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (stubPort) {
  // A model that answers at once with a little delay, so that turns overlap.
  http.createServer((req, res) => {
    req.resume();
    req.on('end', () => setTimeout(() => {
      res.setHeader('content-type', 'application/json');
      res.end(JSON.stringify({stop_reason: 'end_turn', content: [{type: 'text', text: 'Hi.'}], usage: {input_tokens: 10, output_tokens: 2}}));
    }, 300));
  }).listen(stubPort).unref();
}

async function webhook(event) {
  const payload = JSON.stringify(event);
  const t = Math.floor(Date.now() / 1000);
  const sig = createHmac('sha256', 'whsec_standin').update(`${t}.${payload}`).digest('hex');
  return (await fetch(`${BASE}/stripe/webhook`, {method: 'POST', headers: {'content-type': 'application/json', 'stripe-signature': `t=${t},v1=${sig}`}, body: payload})).status;
}

const editors = async (owner, w) => {
  const m = await owner.call('workspace.list-members', {'workspace-id': w});
  return (m.members ?? m).filter(x => ['member', 'admin', 'owner'].includes(x.role)).length;
};

console.log('Plans and money (billing on)');

await proof('B1', 'editor invitations accepted at once stay within the seats (trial: 3)', async () => {
  const ann = user('BillAnn');
  const w = await ann.workspace();
  const people = [1, 2, 3, 4, 5, 6].map(i => user(`BillEd${i}`));
  const tokens = [];
  for (const p of people) {
    const {'invite-url': url} = await ann.call('workspace.invite', {'workspace-id': w, email: p.email, role: 'member'});
    tokens.push(url.split('/').pop());
  }
  await Promise.allSettled(people.map((p, i) => p.call('workspace.accept-invitation', {token: tokens[i]})));
  const n = await editors(ann, w);
  assert.ok(n <= 3, `${n} editors on a 3-seat trial`);
});

// A trial workspace whose 3 editor seats are taken (the owner and two editors).
async function fullWorkspace(prefix) {
  const ann = user(`${prefix}Owner`);
  const w = await ann.workspace();
  for (const name of [`${prefix}Ed1`, `${prefix}Ed2`]) {
    const p = user(name);
    const {'invite-url': url} = await ann.call('workspace.invite', {'workspace-id': w, email: p.email, role: 'member'});
    await p.call('workspace.accept-invitation', {token: url.split('/').pop()});
  }
  return {ann, w};
}

await proof('B1b', 'the invitation link (/invite/…) doesn\'t add an editor past the seats', async () => {
  // Invited while there was room; the seats filled up before the link was opened.
  const ann = user('BillLinkOwner');
  const w = await ann.workspace();
  const late = user('BillLinkLate');
  await late.call('account.get-user');
  const {'invite-url': url} = await ann.call('workspace.invite', {'workspace-id': w, email: late.email, role: 'member'});
  for (const name of ['BillLinkEd1', 'BillLinkEd2']) {
    const p = user(name);
    const {'invite-url': u} = await ann.call('workspace.invite', {'workspace-id': w, email: p.email, role: 'member'});
    await p.call('workspace.accept-invitation', {token: u.split('/').pop()});
  }
  await late.get(`/invite/${url.split('/').pop()}`);
  const n = await editors(ann, w);
  assert.ok(n <= 3, `${n} editors on a 3-seat trial`);
});

await proof('B1c', 'approving a role request doesn\'t make an editor past the seats', async () => {
  const {ann, w} = await fullWorkspace('BillReq');
  const vic = user('BillReqViewer');
  const {'invite-url': url} = await ann.call('workspace.invite', {'workspace-id': w, email: vic.email, role: 'viewer'});
  await vic.call('workspace.accept-invitation', {token: url.split('/').pop()});
  await vic.call('workspace.request-role-change', {'workspace-id': w, role: 'member'});
  const vicId = (await vic.call('account.get-user'))['user-id'];
  try { await ann.call('workspace.resolve-role-request', {'workspace-id': w, 'user-id': vicId, approve: true}); } catch (e) { if (e.status !== 402) throw e; }
  const n = await editors(ann, w);
  assert.ok(n <= 3, `${n} editors on a 3-seat trial`);
});

await proof('B2','a viewer\'s invitation can be taken when the editor seats are full (viewers are free)', async () => {
  const ann = user('BillAnn2');
  const w = await ann.workspace();
  for (const name of ['BillFull1', 'BillFull2']) {
    const p = user(name);
    const {'invite-url': url} = await ann.call('workspace.invite', {'workspace-id': w, email: p.email, role: 'member'});
    await p.call('workspace.accept-invitation', {token: url.split('/').pop()});
  }
  const val = user('BillVal');
  await ann.call('workspace.invite', {'workspace-id': w, email: val.email, role: 'viewer'});
  const mine = await val.call('account.list-invitations');
  const inv = mine.find(i => i['workspace-id'] === w);
  await val.call('account.accept-invitation', {'invitation-id': inv['invitation-id']});
});

await proof('B3', 'AI turns at once don\'t spend more credits than are left (trial: 25)', async () => {
  if (!stubPort) throw new Error('needs AI_STUB_PORT');
  const ann = user('BillAi');
  const w = await ann.workspace();
  const outcomes = await Promise.allSettled(Array.from({length: 40}, (_, i) =>
    ann.call('ai.chat', {'workspace-id': w, messages: [{role: 'user', content: `Hello ${i}`}]})));
  const ok = outcomes.filter(o => o.status === 'fulfilled').length;
  const credits = await ann.call('workspace.get-ai-credits', {'workspace-id': w});
  assert.ok(credits.used <= credits.allowance, `${ok} turns ran: ${credits.used} credits used of ${credits.allowance}`);
});

await proof('B4', 'a Stripe event that failed once is handled when Stripe sends it again', async () => {
  const ann = user('BillBuy');
  const w = await ann.workspace();
  const before = (await ann.call('workspace.get-ai-credits', {'workspace-id': w}))['bought-left'];
  const session = (workspace) => ({id: `cs_audit_${w}`, object: 'checkout.session', payment_status: 'paid',
    metadata: {kind: 'ai-credits', workspace_id: workspace, credits: '100'}});
  const id = `evt_audit_${uuid()}`;
  // The first delivery fails (here: its workspace isn't there yet; in life, the database blinked).
  const first = await webhook({id, type: 'checkout.session.completed', data: {object: session(uuid())}});
  assert.equal(first, 500, 'the first delivery fails');
  // Stripe sends it again; this time it can be handled.
  const second = await webhook({id, type: 'checkout.session.completed', data: {object: session(w)}});
  assert.equal(second, 200);
  const after = (await ann.call('workspace.get-ai-credits', {'workspace-id': w}))['bought-left'];
  assert.equal(after - before, 100, 'the 100 credits paid for were never added: the failed event was marked done');
});

await proof('B5', 'an upload by a single link (assets.presign) can\'t go past the storage limit', async () => {
  const ann = user('BillStore');
  const w = await ann.workspace();
  // Fill the trial's 5 GB with declared files (64 MB each) until the limit says no.
  let full = false;
  for (let i = 0; i < 100 && !full; i++) {
    try {
      await ann.call('attachment.initiate-upload', {'workspace-id': w, 'attachment-id': uuid(), 'file-name': 'big.bin', 'file-size': 64 * 1024 * 1024, 'num-of-parts': 1});
    } catch (e) { full = e.status === 402; }
  }
  assert.ok(full, 'the limit is reached');
  let refused = false;
  try {
    const {'upload-url': url} = await ann.call('assets.presign', {'workspace-id': w, 'content-type': 'application/octet-stream'});
    await ann.put(url, Buffer.alloc(1024 * 1024), 'application/octet-stream');
  } catch (e) { refused = true; }
  assert.ok(refused, 'a 1 MB file went in past the storage limit');
});

await proof('B6', 'an upload in parts can\'t be bigger than it said it would be', async () => {
  const ann = user('BillParts');
  const w = await ann.workspace();
  const id = uuid();
  const {parts} = await ann.call('attachment.initiate-upload', {'workspace-id': w, 'attachment-id': id, 'file-name': 'small.bin', 'file-size': 10, 'num-of-parts': 1});
  await ann.put(parts[0].url, Buffer.alloc(8 * 1024 * 1024), 'application/octet-stream');
  let refused = false;
  try { await ann.call('attachment.complete-upload', {'workspace-id': w, 'attachment-id': id}); } catch (e) { refused = e.status >= 400; }
  assert.ok(refused, 'declared 10 bytes, stored 8 MB (the storage limit counts 10)');
});

await proof('B7', 'an import can\'t bring files past the storage limit', async () => {
  // A board with a 1 MB file, exported from a workspace with room.
  const src = user('BillExport');
  const sw = await src.workspace();
  const board = boardWrite({parent: await sharedSection(src, sw), title: 'With a file'});
  await src.write(sw, [board.item]);
  const {'upload-url': url, url: fileUrl} = await src.call('assets.presign', {'workspace-id': sw, 'content-type': 'application/octet-stream', 'item-id': board.id});
  await src.put(url, Buffer.alloc(1024 * 1024, 7), 'application/octet-stream');
  // An image on the board shows it (an export takes the files its items use).
  await src.write(sw, [{'item-id': uuid(), 'parent-id': board.id, 'item-type': 'object', title: '',
    data: JSON.stringify(['^ ', '~:object-type', '~:image', '~:src', fileUrl])}]);
  const file = Buffer.from(await (await fetch(`${BASE}/api/workspace.export`, {method: 'POST',
    headers: {'content-type': 'application/json', 'x-dev-user': src.email}, body: JSON.stringify({params: {'item-id': board.id}})})).arrayBuffer());
  // A workspace whose storage is full.
  const ann = user('BillImport');
  const w = await ann.workspace();
  for (let full = false, i = 0; i < 100 && !full; i++) {
    try {
      await ann.call('attachment.initiate-upload', {'workspace-id': w, 'attachment-id': uuid(), 'file-name': 'big.bin', 'file-size': 64 * 1024 * 1024, 'num-of-parts': 1});
    } catch (e) { full = e.status === 402; }
  }
  const res = await fetch(`${BASE}/api/workspace.import?workspace-id=${w}`, {method: 'POST', headers: {'x-dev-user': ann.email}, body: file});
  assert.equal(res.status, 402, `the import with its file went in (${res.status}) past the storage limit`);
});

await proof('B8', 'a subscription event that arrives late doesn\'t undo a newer one (a cancelled plan stays cancelled)', async () => {
  const ann = user('BillSub');
  const w = await ann.workspace();
  const sub = (status, created) => ({id: `sub_audit_${w}`, object: 'subscription', status, customer: `cus_audit_${w}`, created,
    metadata: {workspace_id: w, plan: 'solo'}, items: {data: []}});
  const t = Math.floor(Date.now() / 1000);
  assert.equal(await webhook({id: `evt_${uuid()}`, type: 'customer.subscription.updated', created: t, data: {object: sub('active', t)}}), 200);
  assert.equal(await webhook({id: `evt_${uuid()}`, type: 'customer.subscription.deleted', created: t + 20, data: {object: sub('canceled', t)}}), 200);
  // An update from before the cancellation, delivered after it (Stripe doesn't keep order).
  assert.equal(await webhook({id: `evt_${uuid()}`, type: 'customer.subscription.updated', created: t + 10, data: {object: sub('active', t)}}), 200);
  const info = await ann.call('workspace.get-plan-info', {'workspace-id': w});
  assert.equal(info.status, 'canceled', `the cancelled subscription is ${info.status} again`);
});

report('server audit, billing');
