// Who reads an uploaded file (GET /assets/{id}): whoever can read the board it
// was uploaded into, as in a drive; a file with no board belongs to the
// workspace's members; "anyone with the link" opens it to everyone, signed in
// or not, until it is turned off. Also: the agent answers a hidden item as a
// missing one.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/asset-access.mjs
import {BASE, assert, boardWrite, join, rejects, run, step, tinyPng, uploadPng, user} from './lib-api.mjs';

const status = async (who, id) => (who ? who.get(`/assets/${id}`) : fetch(`${BASE}/assets/${id}`)).then(r => r.status);

await run('asset access', async () => {
  const alice = user('AsAlice'), bob = user('AsBob'), carol = user('AsCarol'), dave = user('AsDave'), eve = user('AsEve');
  const w = await alice.workspace();
  await join(alice, w, bob, 'member');
  await join(alice, w, carol, 'member');
  const board = boardWrite({title: 'Plans'});
  await alice.write(w, [board.item]);
  const own = await uploadPng(alice, w, tinyPng, board.id);
  const workspaceLevel = await uploadPng(alice, w);

  await step('members read a board\'s files and a workspace-level file', async () => {
    for (const who of [alice, bob]) {
      assert.equal(await status(who, own), 200);
      assert.equal(await status(who, workspaceLevel), 200);
    }
  });

  await step('people outside the workspace and signed-out readers get 404', async () => {
    assert.equal(await status(eve, own), 404);
    assert.equal(await status(eve, workspaceLevel), 404);
    assert.equal(await status(null, own), 404);
    assert.equal(await status(null, 'f3ff0000-0000-4000-8000-000000000000'), 404);
  });

  await step('someone who opens a board by its public access reads its files, and no others', async () => {
    assert.equal(await status(dave, own), 404);
    await alice.call('items.set-public-access', {'item-id': board.id, access: 'view'});
    await dave.call('items.open-public', {'item-id': board.id});
    assert.equal(await status(dave, own), 200);
    assert.equal(await status(dave, workspaceLevel), 404);
    await alice.call('items.set-public-access', {'item-id': board.id, access: 'disabled'});
    assert.equal(await status(dave, own), 404);
  });

  await step('files of a private team\'s board are 404 for those not in the team', async () => {
    const made = await alice.call('team.create', {'workspace-id': w, name: 'Secret', 'private?': true});
    const secretBoard = boardWrite({parent: made['section-id'], title: 'Hidden'});
    await alice.write(w, [secretBoard.item]);
    const secret = await uploadPng(alice, w, tinyPng, secretBoard.id);
    assert.equal(await status(alice, secret), 200);
    assert.equal(await status(bob, secret), 404);
    assert.equal(await status(carol, secret), 404);
    // Nor can they upload into it.
    await rejects(bob.call('assets.presign', {'workspace-id': w, 'content-type': 'image/png', 'item-id': secretBoard.id}), 403);
    await alice.call('team.add-members', {'team-id': made['team-id'], 'user-ids': [(await bob.call('workspace.list-members', {'workspace-id': w})).find(m => m.email === bob.email)['user-id']]});
    assert.equal(await status(bob, secret), 200);
    assert.equal(await status(carol, secret), 404);
  });

  await step('only editors of the board turn "anyone with the link" on, and it opens the file to everyone', async () => {
    assert.equal((await alice.call('assets.get-link-access', {'asset-id': own}))['link-access'], false);
    const viewer = user('AsViewer');
    await join(alice, w, viewer, 'viewer');
    await rejects(viewer.call('assets.set-link-access', {'asset-id': own, on: true}), 404);
    await rejects(eve.call('assets.set-link-access', {'asset-id': own, on: true}), 404);
    await rejects(alice.call('assets.set-link-access', {'asset-id': workspaceLevel, on: true}), 404);
    assert.equal(await status(null, own), 404);
    assert.deepEqual(await alice.call('assets.set-link-access', {'asset-id': own, on: true}), {'link-access': true});
    assert.equal(await status(null, own), 200);
    assert.equal(await status(eve, own), 200);
    assert.equal((await viewer.call('assets.get-link-access', {'asset-id': own}))['link-access'], true);
  });

  await step('turning it off takes effect at once', async () => {
    await alice.call('assets.set-link-access', {'asset-id': own, on: false});
    assert.equal(await status(null, own), 404);
    assert.equal(await status(eve, own), 404);
    assert.equal(await status(bob, own), 200);
  });

  await step('the download address of an attachment follows the same rule', async () => {
    const id = crypto.randomUUID();
    const started = await alice.call('attachment.initiate-upload', {'workspace-id': w, 'item-id': board.id, 'attachment-id': id,
      'content-type': 'image/png', 'file-name': 'a.png', 'file-size': tinyPng.length, 'num-of-parts': 1});
    await alice.put(started.parts[0].url, tinyPng, 'image/png');
    await alice.call('attachment.complete-upload', {'workspace-id': w, 'attachment-id': id});
    assert.equal(await status(bob, id), 200);
    assert.match((await bob.call('attachment.download', {'attachment-id': id})).url, /\/assets\//);
    await rejects(eve.call('attachment.download', {'attachment-id': id}), 404);
  });

  await step('an agent names a hidden item and gets what a missing one gets', async () => {
    const made = await alice.call('team.create', {'workspace-id': w, name: 'Vault', 'private?': true});
    const hidden = boardWrite({parent: made['section-id'], title: 'Vault board'});
    await alice.write(w, [hidden.item]);
    const mcp = async (me, name, args) => {
      const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', 'x-dev-user': me.email},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
      return (await res.json()).result;
    };
    const missing = crypto.randomUUID();
    const answer = async (id, name, args) => (await mcp(bob, name, {...args(id)})).content[0].text;
    // Each caller-named id: the board itself, the id of an object, a thread, a parent, a stack, a task.
    for (const [name, args] of [
      ['get_board', id => ({board_id: id})],
      ['update_objects', id => ({board_id: board.id, objects: [{id, text: 'x'}]})],
      ['delete_objects', id => ({board_id: board.id, ids: [id]})],
      ['add_comment', id => ({board_id: board.id, text: 'hi', thread_id: id})],
      ['add_comment', id => ({board_id: board.id, text: 'hi', object_id: id})],
      ['create_doc', id => ({workspace_id: w, title: 'Doc', parent_id: id})],
      ['create_board', id => ({workspace_id: w, title: 'B', parent_id: id})],
      ['add_objects', id => ({board_id: board.id, objects: [{type: 'connector', from: id, to: id}]})],
      ['add_objects', id => ({board_id: board.id, objects: [{type: 'mindmap_node', text: 'n', parent: id}]})],
      ['add_objects', id => ({board_id: board.id, objects: [{type: 'card', text: 'c', stack: id}]})],
    ]) {
      const a = await answer(hidden.id, name, args), b = await answer(missing, name, args);
      assert.equal(a.replaceAll(hidden.id, 'ID'), b.replaceAll(missing, 'ID'), `${name}: a hidden item answers as a missing one`);
    }
  });
});
