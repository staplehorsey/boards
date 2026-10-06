// Favorites: each user's pinlist of items in a workspace (favorites.*).
//
//   BOARDS_URL=http://localhost:8697 node tests/server/favorites.mjs
import {assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

await run('favorites', async () => {
  const alice = user('FavAlice'), bob = user('FavBob'), eve = user('FavEve');
  const w = await alice.workspace();
  await join(alice, w, bob, 'member');
  const boards = [boardWrite({title: 'One'}), boardWrite({title: 'Two'}), boardWrite({title: 'Three'})];
  await alice.write(w, boards.map(b => b.item));
  const [a, b, c] = boards.map(x => x.id);
  const ids = list => list.items.map(i => i['item-id']);

  await step('a new user has no favorites', async () => {
    assert.deepEqual((await alice.call('favorites.list', {'workspace-id': w})).items, []);
  });

  await step('adding puts the item last and is idempotent', async () => {
    await alice.call('favorites.add', {'workspace-id': w, 'item-id': a});
    await alice.call('favorites.add', {'workspace-id': w, 'item-id': b});
    const out = await alice.call('favorites.add', {'workspace-id': w, 'item-id': a});
    assert.deepEqual(ids(out), [a, b]);
    assert.deepEqual(ids(await alice.call('favorites.add', {'workspace-id': w, 'item-id': c})), [a, b, c]);
  });

  await step('they are the user\'s own', async () => {
    assert.deepEqual((await bob.call('favorites.list', {'workspace-id': w})).items, []);
    await bob.call('favorites.add', {'workspace-id': w, 'item-id': c});
    assert.deepEqual(ids(await bob.call('favorites.list', {'workspace-id': w})), [c]);
    assert.deepEqual(ids(await alice.call('favorites.list', {'workspace-id': w})), [a, b, c]);
  });

  await step('reordering moves an item before another, or last', async () => {
    assert.deepEqual(ids(await alice.call('favorites.reorder', {'workspace-id': w, 'item-id': c, 'before-id': a})), [c, a, b]);
    assert.deepEqual(ids(await alice.call('favorites.reorder', {'workspace-id': w, 'item-id': c})), [a, b, c]);
    await rejects(alice.call('favorites.reorder', {'workspace-id': w, 'item-id': crypto.randomUUID()}), 404);
  });

  await step('removing takes it out', async () => {
    assert.deepEqual(ids(await alice.call('favorites.remove', {'workspace-id': w, 'item-id': b})), [a, c]);
    assert.deepEqual(ids(await alice.call('favorites.remove', {'workspace-id': w, 'item-id': b})), [a, c]);
  });

  await step('only what the user can read, in their workspace', async () => {
    await rejects(eve.call('favorites.list', {'workspace-id': w}), 403);
    const other = await eve.workspace();
    await rejects(eve.call('favorites.add', {'workspace-id': other, 'item-id': a}), 404);
    await rejects(alice.call('favorites.add', {'workspace-id': w, 'item-id': crypto.randomUUID()}), 404);
  });
});
