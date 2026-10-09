// Server audit (docs/SERVER-AUDIT.md), the proofs about diff writes (lane H:
// an item written as the diff of its data, `{diff, base}`, merged into what
// is stored, server/src/diff.rs): that every diff lands, and that history
// and a retry see what really happened. They need a server with diff writes
// (lane H's branch); on one without, they fail.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/audit-diff.mjs
import {user, uuid} from './lib-api.mjs';
import {assert, proof, report, sharedSection, socket} from './audit-lib.mjs';

const ann = user('DiffAnn');
const w = await ann.workspace();
const section = await sharedSection(ann, w);

// A doc page and a paragraph whose text is a map of characters (key → character).
async function paragraph(chars) {
  const page = uuid(), block = uuid();
  const nodes = ['^ ', ...Object.entries(chars).flat()];
  await ann.write(w, [
    {'item-id': page, 'parent-id': section, 'item-type': 'file', title: 'Doc', data: JSON.stringify(['^ ', '~:file-type', '~:page', '~:title', 'Doc'])},
    {'item-id': block, 'parent-id': page, 'item-type': 'block', title: '', data: JSON.stringify(['^ ', '~:tag', '~:p', '~:nodes', ['~#AVLMap', nodes]])},
  ]);
  const stored = await ann.call('items.get', {'item-id': block});
  return {page, block, base: stored.stag};
}
// A diff setting characters (key → character) of a paragraph.
const setChars = chars => JSON.stringify(['^ ', '~:nw', ['^ ', '~:nodes', ['^ ', '~:ow', ['^ ', ...Object.entries(chars).flat()]]]]);
const diffWrite = (p, chars, base = p.base) => ({'item-id': p.block, 'parent-id': p.page, 'item-type': 'block', title: '', diff: setChars(chars), base});
const text = async block => (await ann.call('items.get', {'item-id': block})).data;

console.log('Diff writes (lane H)');

await proof('D1', 'two diffs of one item in one write both land', async () => {
  const p = await paragraph({'12/a/': 'H'});
  const s = await socket(`workspace-id=${w}`, {'x-dev-user': ann.email});
  // Typing fast: two diffs of the paragraph go out together.
  const answer = await s.write([diffWrite(p, {'13/b/': 'i'}), diffWrite(p, {'14/c/': '!'})]);
  s.close();
  assert.equal(answer.type, 'written', JSON.stringify(answer));
  const data = await text(p.block);
  assert.ok(data.includes('13/b/') && data.includes('14/c/'), `the first diff was dropped: ${data}`);
});

await proof('D2', 'held: history keeps the paragraph as merged, not as the diff', async () => {
  const p = await paragraph({'12/a/': 'H'});
  await ann.write(w, [diffWrite(p, {'13/b/': 'i'})]);
  const log = await ann.call('items.list-log', {'item-id': p.page});
  const entries = Array.isArray(log) ? log : log.entries;
  const last = entries.find(e => (e['item-id'] ?? e.item?.['item-id']) === p.block);
  const data = last.item?.data ?? last.data;
  assert.ok(data.includes('12/a/') && data.includes('13/b/'), `history holds: ${data}`);
});

await proof('D3', 'a diff sent again (its answer was lost) doesn\'t undo a newer change', async () => {
  const p = await paragraph({'12/a/': 'H'});
  const first = diffWrite(p, {'12/a/': 'J'});
  await ann.write(w, [first]);
  // Someone else changes the same character after it.
  await ann.write(w, [diffWrite(p, {'12/a/': 'K'})]);
  // The first writer never heard the answer and sends the same write again.
  await ann.write(w, [first]);
  const data = await text(p.block);
  assert.ok(data.includes('"K"'), `the newer change was undone: ${data}`);
});

await proof('D4', 'a diff of a deleted item leaves it deleted (and says so), unless the write restores it', async () => {
  const p = await paragraph({'12/a/': 'H'});
  const s = await socket(`workspace-id=${w}`, {'x-dev-user': ann.email});
  // Someone deletes the paragraph; a writer who hasn't heard sends a diff of it.
  await ann.write(w, [{'item-id': p.block, 'parent-id': p.page, 'item-type': 'block', title: '', deleted: true, data: JSON.stringify(['^ ', '~:tag', '~:p'])}]);
  const answer = await s.write([diffWrite(p, {'13/b/': 'i'}, (await ann.call('items.get', {'item-id': p.block})).stag)]);
  assert.equal(answer.type, 'written', JSON.stringify(answer));
  assert.ok((answer.deleted ?? []).some(i => i['item-id'] === p.block), `not answered as deleted: ${JSON.stringify(answer)}`);
  const kept = await ann.call('items.get', {'item-id': p.block});
  assert.ok(kept.deleted, 'the diff undeleted the item');
  // The same diff, restoring.
  const back = await s.write([{...diffWrite(p, {'14/c/': '!'}, kept.stag), restore: true}]);
  s.close();
  assert.equal(back.type, 'written', JSON.stringify(back));
  const now = await ann.call('items.get', {'item-id': p.block});
  assert.ok(!now.deleted, 'a restoring diff left it deleted');
});

await proof('D5', 'two concurrent reaction diffs of one comment both land', async () => {
  const p = await paragraph({'12/a/': 'H'});
  const comment = uuid();
  const annId = (await ann.call('account.get-user'))['user-id'];
  await ann.write(w, [{'item-id': comment, 'parent-id': p.page, 'item-type': 'comment', title: '',
    data: JSON.stringify(['^ ', '~:user-id', `~u${annId}`, '~:text', 'hi', '~:user-reactions', ['^ ']])}]);
  const base = (await ann.call('items.get', {'item-id': comment})).stag;
  const react = (user, emoji) => ({'item-id': comment, 'parent-id': p.page, 'item-type': 'comment', title: '', base,
    diff: JSON.stringify(['^ ', '~:nw', ['^ ', '~:user-reactions', ['^ ', '~:ow', ['^ ', user, ['~#set', [emoji]]]]]])});
  const s = await socket(`workspace-id=${w}`, {'x-dev-user': ann.email});
  // Two reactions, each made against the same version (as two clients do).
  await s.write([react('~ua1', '👍')]);
  await s.write([react('~ub2', '🎉')]);
  s.close();
  const data = (await ann.call('items.get', {'item-id': comment})).data;
  assert.ok(data.includes('a1') && data.includes('👍') && data.includes('b2') && data.includes('🎉'), `a reaction was lost: ${data}`);
});

await proof('D6', 'a diff sets updated-by, and touches the parent doc', async () => {
  const p = await paragraph({'12/a/': 'H'});
  const annId = (await ann.call('account.get-user'))['user-id'];
  const before = await ann.call('items.get', {'item-id': p.page});
  await ann.write(w, [diffWrite(p, {'13/b/': 'i'})]);
  const block = await ann.call('items.get', {'item-id': p.block});
  const page = await ann.call('items.get', {'item-id': p.page});
  assert.equal(block['updated-by'], annId);
  assert.equal(page['updated-by'], annId);
  assert.ok(new Date(page.updated) >= new Date(before.updated), 'the doc was not touched');
});

report('server audit, diff writes');
