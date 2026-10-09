// "Modified by and when" (the original's): every item answers who last
// changed it (`updated-by`, with `updated`) from items.sync, items.get and
// items.list; and writing objects on a board makes the board's `updated` and
// `updated-by` theirs, once per board per write, without sending the board
// again (its stag stays), so a folder shows when a board was last edited.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/updated-by.mjs
import {assert, boardWrite, join, run, step, transit, user, uuid} from './lib-api.mjs';
import {sharedSection, sticky} from './audit-lib.mjs';

await run('updated by', async () => {
  const ann = user('ModAnn'), bob = user('ModBob');
  const id = async u => (await u.call('account.get-user'))['user-id'];
  const [annId, bobId] = [await id(ann), await id(bob)];
  const w = await ann.workspace();
  await join(ann, w, bob, 'member');
  const section = await sharedSection(ann, w);
  const a = boardWrite({parent: section, title: 'A'}), b = boardWrite({parent: section, title: 'B'});
  await ann.write(w, [a.item, b.item]);
  const get = itemId => ann.call('items.get', {'item-id': itemId});
  let before;

  await step('a new item is its writer\'s', async () => {
    before = {a: await get(a.id), b: await get(b.id)};
    assert.equal(before.a['updated-by'], annId);
    assert.ok(before.a.updated);
  });

  await step('objects written on boards make the boards last changed by their writer, once each', async () => {
    await new Promise(r => setTimeout(r, 20));
    const [s1, s2, s3] = [sticky(a.id, 'one'), sticky(a.id, 'two'), sticky(b.id, 'three')];
    const {stag} = await bob.call('items.sync', {'workspace-id': w, since: 0, items: [s1, s2, s3]});
    // The objects: items.get, items.list and items.sync say who.
    assert.equal((await get(s1['item-id']))['updated-by'], bobId);
    const listed = await ann.call('items.list', {'parent-id': a.id});
    assert.deepEqual(listed.map(i => i['updated-by']), [bobId, bobId]);
    const changed = (await ann.call('items.sync', {'workspace-id': w, since: before.a.stag})).items;
    assert.ok(changed.filter(i => i['item-type'] === 'object').every(i => i['updated-by'] === bobId), JSON.stringify(changed));
    // The boards: changed now, by Bob; not sent again (their stag stays).
    for (const [board, was] of [[a.id, before.a], [b.id, before.b]]) {
      const now = await get(board);
      assert.equal(now['updated-by'], bobId);
      assert.ok(new Date(now.updated) > new Date(was.updated), `${now.updated} after ${was.updated}`);
      assert.equal(now.stag, was.stag);
      assert.ok(now.stag < stag);
    }
    // The folder view's list of boards says so too.
    const boards = await ann.call('items.list', {'parent-id': section});
    assert.equal(boards.find(i => i['item-id'] === a.id)['updated-by'], bobId);
  });

  await step('changing the board itself is its writer\'s', async () => {
    await ann.write(w, [{...a.item, title: 'A, renamed', data: transit({'file-type': ':board', title: 'A, renamed', 'task-container-id': a.container})}]);
    const now = await get(a.id);
    assert.equal(now['updated-by'], annId);
    assert.equal(now.title, 'A, renamed');
  });

  await step('a comment or a folder doesn\'t change the board\'s time', async () => {
    const was = await get(b.id);
    await bob.write(w, [{'item-id': uuid(), 'parent-id': section, 'item-type': 'folder', title: 'F', data: transit({title: 'F'})}]);
    assert.equal((await get(b.id)).updated, was.updated);
  });
});
