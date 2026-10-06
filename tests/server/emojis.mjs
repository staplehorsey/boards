// Custom emojis: upload, list and delete per workspace (emoji.*).
//
//   BOARDS_URL=http://localhost:8697 node tests/server/emojis.mjs
import {assert, join, rejects, run, step, uploadPng, user} from './lib-api.mjs';

await run('emojis', async () => {
  const alice = user('EmojiAlice'), bob = user('EmojiBob'), carol = user('EmojiCarol'), eve = user('EmojiEve');
  const w = await alice.workspace();
  await join(alice, w, bob, 'member');
  await join(alice, w, carol, 'viewer');
  const other = await eve.workspace();
  let party;

  await step('a member adds an emoji from an upload', async () => {
    const asset = await uploadPng(bob, w);
    ({emoji: party} = await bob.call('emoji.create', {'workspace-id': w, name: 'party-parrot', 'asset-id': asset}));
    assert.equal(party.name, 'party-parrot');
    assert.match(party.url, new RegExp(`/assets/${asset}$`));
    const res = await bob.get(`/assets/${asset}`);
    assert.equal(res.headers.get('content-type'), 'image/png');
  });

  await step('everyone in the workspace lists it, nobody else', async () => {
    for (const who of [alice, bob, carol]) {
      const list = await who.call('emoji.list', {'workspace-id': w});
      assert.deepEqual(list.map(e => e.name), ['party-parrot']);
    }
    await rejects(eve.call('emoji.list', {'workspace-id': w}), 403);
    assert.deepEqual(await eve.call('emoji.list', {'workspace-id': other}), []);
  });

  await step('names are checked: pattern, uniqueness, who may add', async () => {
    const asset = await uploadPng(alice, w);
    await rejects(alice.call('emoji.create', {'workspace-id': w, name: 'x', 'asset-id': asset}), 400);
    await rejects(alice.call('emoji.create', {'workspace-id': w, name: 'has space', 'asset-id': asset}), 400);
    await rejects(alice.call('emoji.create', {'workspace-id': w, name: 'Party-Parrot', 'asset-id': asset}), 409, 'emoji-name-taken');
    await rejects(carol.call('emoji.create', {'workspace-id': w, name: 'viewer-emoji', 'asset-id': asset}), 403);
    await rejects(alice.call('emoji.create', {'workspace-id': w, name: 'no-asset', 'asset-id': crypto.randomUUID()}), 400);
    // An upload from another workspace isn't usable here.
    const foreign = await uploadPng(eve, other);
    await rejects(alice.call('emoji.create', {'workspace-id': w, name: 'foreign', 'asset-id': foreign}), 400);
    // Only pictures.
    const {'asset-id': text, 'upload-url': url} = await alice.call('assets.presign', {'workspace-id': w, 'content-type': 'text/html'});
    await alice.put(url, '<b>x</b>', 'text/html');
    await rejects(alice.call('emoji.create', {'workspace-id': w, name: 'not-a-picture', 'asset-id': text}), 400);
  });

  await step('a member deletes their own, an admin any, others none', async () => {
    const asset = await uploadPng(alice, w);
    const {emoji: mine} = await alice.call('emoji.create', {'workspace-id': w, name: 'admins-own', 'asset-id': asset});
    const none = await bob.call('emoji.delete', {'workspace-id': w, 'emoji-ids': [mine['emoji-id']]});
    assert.equal(none.deleted, 0);
    assert.equal((await alice.call('emoji.list', {'workspace-id': w})).length, 2);
    const some = await alice.call('emoji.delete', {'workspace-id': w, 'emoji-ids': [party['emoji-id'], mine['emoji-id']]});
    assert.equal(some.deleted, 2);
    assert.deepEqual(await bob.call('emoji.list', {'workspace-id': w}), []);
  });
});
