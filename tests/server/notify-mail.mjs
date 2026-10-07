// Notifications by email: what goes out (mentions, replies, assignments,
// reactions, file invitations, access and role requests), what the person's
// preferences (notifications.preference) turn off, the daily digest at 8 in
// their morning, unsubscribe links, and the time zone the app reports.
// Mail is read back through the development server's capture
// (`GET /auth/dev-mail?to=&run=1`, DEV_AUTH=1 without SMTP_URL).
//
//   BOARDS_URL=http://localhost:8850 node tests/server/notify-mail.mjs
import {BASE, assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

// Transit JSON: strings starting with ":" are keywords, uuid(…) a UUID, set([…]) a set.
const U = Symbol('uuid');
const uuid = id => ({[U]: id});
const set = items => ({set: items});
const enc = v => {
  if (v === null || v === undefined) return null;
  if (typeof v === 'string') return v.startsWith(':') ? `~${v}` : v;
  if (v[U]) return `~u${v[U]}`;
  if (v instanceof Map) return ['^ ', ...[...v].flatMap(([k, x]) => [enc(k), enc(x)])];
  if (v.set) return ['~#set', v.set.map(enc)];
  if (Array.isArray(v)) return v.map(enc);
  if (typeof v === 'object') return ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])];
  return v;
};
const transit = v => JSON.stringify(enc(v));
const write = (who, w, items) => who.call('items.sync', {'workspace-id': w, since: 0,
  items: items.map(i => ({deleted: false, title: '', ...i, data: transit(i.data)}))});
const comment = (id, board, author, attachedTo, blocks, extra = {}) => ({
  'item-id': id, 'parent-id': board, 'item-type': 'comment',
  data: {content: blocks, 'user-id': uuid(author), 'attached-to-id': uuid(attachedTo), ...extra}});
const mention = (id, name) => [':ref', {'user-id': uuid(id)}, name];

// The mail captured for `who`, after the notification pass ran (as at `at`).
async function mail(who, {at} = {}) {
  const res = await fetch(`${BASE}/auth/dev-mail?to=${encodeURIComponent(who.email)}&run=1${at ? `&at=${encodeURIComponent(at)}` : ''}`);
  assert.equal(res.status, 200, 'GET /auth/dev-mail needs DEV_AUTH=1');
  // Invitations (kind "other") are captured too; these are about notifications.
  return (await res.json()).filter(m => m.kind !== 'other');
}
const kinds = list => list.map(m => m.kind);
// Sets one of the person's notification preferences (as the settings page does).
const prefer = (who, type, on) => who.call('account.update-user-data',
  {data: transit({notifications: {settings: {email: {[`notifications.preference/${type}`]: on}}}})});

await run('notify-mail', async () => {
  const ann = user('MailAnn'), bob = user('MailBob'), carol = user('MailCarol'), dave = user('MailDave'), vic = user('MailVic');
  const w = await ann.workspace();
  await join(ann, w, bob, 'member');
  await join(ann, w, vic, 'viewer');
  const id = async who => (await who.call('account.get-user'))['user-id'];
  // x-dev-user accounts are named by their email.
  const A = ann.email;
  const annId = await id(ann), bobId = await id(bob);
  const board = boardWrite({title: 'Roadmap'});
  await ann.write(w, [board.item]);
  const object = crypto.randomUUID();
  const thread = crypto.randomUUID();

  await step('a mention is emailed, with the words, a link to the notification and an unsubscribe link', async () => {
    await write(ann, w, [comment(thread, board.id, annId, object, [[':p', 'Hi ', mention(bobId, '@MailBob'), ' see this']])]);
    const list = await mail(bob);
    assert.deepEqual(kinds(list), ['mention']);
    const [m] = list;
    assert.equal(m.subject, `${A} mentioned you in Roadmap`);
    assert.match(m.text, /> Hi @MailBob see this/);
    assert.match(m.text, new RegExp(`/inbox/[0-9a-f-]+\\?workspace=${w}`));
    assert.match(m.html, /<blockquote[^>]*>Hi @MailBob see this<\/blockquote>/);
    assert.match(m.unsubscribe, /\/unsubscribe\/[A-Za-z0-9_-]+\?type=mention$/);
    assert.ok(m.sent);
    assert.deepEqual(kinds(await mail(ann)), [], 'the author hears nothing');
  });

  await step('assignments are off by email until turned on; a type turned off is not sent', async () => {
    const container = board.container, task = crypto.randomUUID();
    await write(ann, w, [
      {'item-id': container, 'parent-id': board.id, 'item-type': 'task-container', data: {}},
      {'item-id': task, 'parent-id': container, 'item-type': 'task', title: 'Ship it', data: {title: 'Ship it', 'assigned-to': uuid(bobId)}}]);
    assert.deepEqual(kinds(await mail(bob)), ['mention'], 'no assignment email by default');
    await prefer(bob, 'assigned', true);
    await prefer(bob, 'mention', false);
    const task2 = crypto.randomUUID();
    await write(ann, w, [{'item-id': task2, 'parent-id': container, 'item-type': 'task', title: 'Write docs', data: {title: 'Write docs', 'assigned-to': uuid(bobId)}},
      comment(crypto.randomUUID(), board.id, annId, object, [[':p', mention(bobId, '@MailBob'), ' again']])]);
    const list = await mail(bob);
    assert.deepEqual(kinds(list), ['assigned', 'mention'], 'the assignment, not the mention');
    assert.equal(list.find(m => m.kind === 'assigned').subject, `${A} assigned you Write docs`);
    await prefer(bob, 'mention', true);
  });

  await step('a notification read before it is emailed is not sent', async () => {
    await write(ann, w, [comment(crypto.randomUUID(), board.id, annId, object, [[':p', mention(bobId, '@MailBob'), ' quick one']])]);
    const {notifications} = await bob.call('notifications.list', {'workspace-id': w});
    await bob.call('notifications.set-read', {'workspace-id': w, 'notification-ids': [notifications[0]['notification-id']]});
    assert.equal((await mail(bob)).length, 2);
  });

  await step('reactions to one\'s comment are emailed only once turned on', async () => {
    const mine = crypto.randomUUID();
    await write(bob, w, [comment(mine, board.id, bobId, object, [[':p', 'My idea']])]);
    const react = emojis => comment(mine, board.id, bobId, object, [[':p', 'My idea']],
      {reactions: {'user-reactions': new Map([[uuid(annId), set(emojis)]])}});
    await write(ann, w, [react(['👍'])]);
    assert.equal((await mail(bob)).length, 2, 'off by default');
    await prefer(bob, 'reaction', true);
    await write(ann, w, [react(['👍', '🎉'])]);
    const [m] = await mail(bob);
    assert.equal(m.kind, 'reaction');
    assert.equal(m.subject, `${A} reacted 🎉 to your comment in Roadmap`);
  });

  await step('sharing a board with a person emails them a file invitation', async () => {
    await ann.call('items.share', {'item-id': board.id, email: carol.email, role: 'viewer'});
    const [m] = await mail(carol);
    assert.equal(m.kind, 'file-invite');
    assert.equal(m.subject, `${A} shared Roadmap with you`);
    assert.match(m.text, new RegExp(`\\?item=${board.id}`));
  });

  await step('access and role requests reach the admins, unless they turned them off', async () => {
    await dave.call('items.request-access', {'item-id': board.id, message: 'Please let me in'});
    let list = await mail(ann);
    assert.deepEqual(kinds(list), ['file-access-request']);
    assert.match(list[0].text, /> Please let me in/);
    await vic.call('workspace.request-role-change', {'workspace-id': w});
    assert.deepEqual(kinds(await mail(ann)), ['role-request', 'file-access-request']);
    await prefer(ann, 'file-access-request', false);
    const erin = user('MailErin');
    await erin.call('items.request-access', {'item-id': board.id});
    assert.equal((await mail(ann)).length, 2);
  });

  await step('the app reports the time zone; the digest goes out at 8 in the person\'s morning, once', async () => {
    await rejects(bob.call('account.update-profile', {'gmt-offset': 999999}), 400);
    await bob.call('account.update-profile', {'tz-region': 'America/New_York', 'gmt-offset': 14400});
    const me = await bob.call('account.get-user');
    assert.equal(me['tz-region'], 'America/New_York');
    assert.equal(me['gmt-offset'], 14400);
    // 12:30 UTC is 8:30 in New York: the next one whose 8:00 is still to come, and an hour before it.
    const at = new Date(); at.setUTCHours(12, 30, 0, 0);
    if (at - 1800e3 <= Date.now()) at.setUTCDate(at.getUTCDate() + 1);
    const before = new Date(at - 3600e3), after = new Date(+at + 1800e3);
    const digests = list => list.filter(m => m.kind === 'digest');
    assert.equal(digests(await mail(bob, {at: before.toISOString()})).length, 0, 'not before 8');
    await write(ann, w, [comment(crypto.randomUUID(), board.id, annId, object, [[':p', mention(bobId, '@MailBob'), ' for the digest']])]);
    const list = digests(await mail(bob, {at: at.toISOString()}));
    assert.equal(list.length, 1);
    assert.match(list[0].subject, /^Your daily digest: \d+ unread notifications?$/);
    assert.match(list[0].text, new RegExp(`${A.replace(/[.]/g, '\\.')} mentioned you in Roadmap: "@MailBob for the digest"`));
    assert.match(list[0].unsubscribe, /type=daily-digest$/);
    assert.equal(digests(await mail(bob, {at: after.toISOString()})).length, 1, 'once a day');
  });

  await step('unsubscribing: the link asks first, the one-click POST turns the type off', async () => {
    const [m] = (await mail(bob)).filter(x => x.kind === 'mention');
    const path = new URL(m.unsubscribe).pathname + new URL(m.unsubscribe).search;
    const page = await fetch(`${BASE}${path}`);
    assert.match(await page.text(), /Stop mention emails\?/);
    const data = async () => (await bob.call('account.get-user')).data;
    assert.doesNotMatch(await data(), /notifications.preference\/mention","?false/, 'a GET changes nothing');
    const res = await fetch(`${BASE}${path}`, {method: 'POST', body: 'List-Unsubscribe=One-Click',
      headers: {'content-type': 'application/x-www-form-urlencoded'}});
    assert.equal(res.status, 200);
    assert.match(await res.text(), /You're unsubscribed/);
    assert.match(await data(), /~:notifications.preference\/mention",false/);
    const bad = await fetch(`${BASE}/unsubscribe/not-a-token?type=mention`, {method: 'POST'});
    assert.match(await bad.text(), /no longer works/);
    // All email off: nothing more is sent.
    await bob.call('account.update-user-data', {data: transit({notifications: {channels: {email: false}}})});
    const before = (await mail(bob)).length;
    await write(ann, w, [comment(crypto.randomUUID(), board.id, annId, thread, [[':p', 'A reply']])]);
    assert.equal((await mail(bob)).length, before);
  });
});
