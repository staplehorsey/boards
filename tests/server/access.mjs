// Asking for access: a viewer asks for editor access (admins approve or
// deny), a person without access asks for a board, and public access with a
// password asks for it once.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/access.mjs
import {assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

await run('access', async () => {
  const alice = user('AccAlice'), bob = user('AccBob'), cy = user('AccCy'), dee = user('AccDee'), eve = user('AccEve');
  const w = await alice.workspace();
  await join(alice, w, bob, 'viewer');
  await join(alice, w, cy, 'viewer');
  await join(alice, w, dee, 'member');

  await step('a viewer asks for editor access; admins list and approve it', async () => {
    assert.equal((await bob.call('workspace.get-role-request', {'workspace-id': w})).requested, false);
    await bob.call('workspace.request-role-change', {'workspace-id': w, role: 'editor'});
    await bob.call('workspace.request-role-change', {'workspace-id': w}); // again: still one
    assert.equal((await bob.call('workspace.get-role-request', {'workspace-id': w})).requested, true);
    const list = await alice.call('workspace.list-role-requests', {'workspace-id': w});
    assert.equal(list.length, 1);
    assert.equal(list[0].email, bob.email);
    assert.equal(list[0].role, 'editor');
    await rejects(bob.call('workspace.list-role-requests', {'workspace-id': w}), 403);
    await rejects(bob.call('workspace.resolve-role-request', {'workspace-id': w, 'user-id': list[0]['user-id'], approve: true}), 403);
    await alice.call('workspace.resolve-role-request', {'workspace-id': w, 'user-id': list[0]['user-id'], approve: true});
    const members = await alice.call('workspace.list-members', {'workspace-id': w});
    assert.equal(members.find(m => m.email === bob.email).role, 'member');
    assert.deepEqual(await alice.call('workspace.list-role-requests', {'workspace-id': w}), []);
    assert.equal((await bob.call('workspace.get-role-request', {'workspace-id': w})).requested, false);
  });

  await step('a denied request leaves a viewer a viewer; editors can\'t ask', async () => {
    await cy.call('workspace.request-role-change', {'workspace-id': w});
    const [req] = await alice.call('workspace.list-role-requests', {'workspace-id': w});
    await alice.call('workspace.resolve-role-request', {'workspace-id': w, 'user-id': req['user-id'], approve: false});
    const members = await alice.call('workspace.list-members', {'workspace-id': w});
    assert.equal(members.find(m => m.email === cy.email).role, 'viewer');
    await rejects(bob.call('workspace.request-role-change', {'workspace-id': w}), 400, 'already-editor');
    await rejects(alice.call('workspace.resolve-role-request', {'workspace-id': w, 'user-id': req['user-id'], approve: true}), 404);
  });

  const board = boardWrite({title: 'Secret plans'});
  await alice.write(w, [board.item]);

  await step('public access with a password asks for it', async () => {
    const fay = user('AccFay');
    await fay.workspace();
    const set = await alice.call('items.set-public-access', {'item-id': board.id, access: 'view', password: 'open-sesame'});
    assert.equal(set['password?'], true);
    assert.equal((await alice.call('items.get-public-access', {'item-id': board.id}))['password?'], true);
    await rejects(eve.call('items.open-public', {'item-id': board.id}), 423, 'password-required');
    await rejects(eve.call('items.open-public', {'item-id': board.id, password: 'nope-nope'}), 423, 'wrong-password');
    await rejects(eve.call('items.sync-shared', {'item-id': board.id}), 423, 'password-required');
    const opened = await eve.call('items.open-public', {'item-id': board.id, password: 'open-sesame'});
    assert.equal(opened['item-id'], board.id);
    assert.equal((await eve.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    // Unlocked once: no password the second time.
    await eve.call('items.open-public', {'item-id': board.id});
    // The owner changes it: people have to unlock again.
    await alice.call('items.set-public-access', {'item-id': board.id, password: 'brand-new-one'});
    await rejects(eve.call('items.open-public', {'item-id': board.id}), 423, 'password-required');
    await eve.call('items.open-public', {'item-id': board.id, password: 'brand-new-one'});
    // Without one, anyone signed in opens it.
    await alice.call('items.set-public-access', {'item-id': board.id, password: null});
    await fay.call('items.open-public', {'item-id': board.id});
    // Members never need it, and only editors change it.
    assert.equal((await cy.call('items.open-public', {'item-id': board.id}))['member?'], true);
    await rejects(eve.call('items.set-public-access', {'item-id': board.id, password: 'hijack-it-now'}), 403);
    await rejects(cy.call('items.set-public-access', {'item-id': board.id, password: 'hijack-it-now'}), 403);
    await alice.call('items.set-public-access', {'item-id': board.id, access: 'disabled'});
    await rejects(fay.call('items.sync-shared', {'item-id': board.id}), 403);
  });

  const fresh = boardWrite({title: 'Needs a request'});
  await alice.write(w, [fresh.item]);

  await step('a person without access sees who to ask, and asks', async () => {
    const info = await eve.call('items.get-access-info', {'item-id': fresh.id});
    assert.deepEqual(info, {'has-access': false, owners: [alice.email], requested: false});
    await rejects(eve.call('items.request-access', {'item-id': fresh.id, message: 'x'.repeat(251)}), 400);
    await eve.call('items.request-access', {'item-id': fresh.id, message: 'Can I see it?'});
    assert.equal((await eve.call('items.get-access-info', {'item-id': fresh.id})).requested, true);
    await rejects(alice.call('items.request-access', {'item-id': fresh.id}), 400);
  });

  await step('editors of the item list the requests and approve or deny', async () => {
    const list = await alice.call('items.list-access-requests', {'item-id': fresh.id});
    assert.equal(list.length, 1);
    assert.equal(list[0].message, 'Can I see it?');
    await rejects(eve.call('items.list-access-requests', {'item-id': fresh.id}), 403);
    await rejects(eve.call('items.resolve-access-request', {'request-id': list[0]['request-id'], approve: true}), 403);
    await alice.call('items.resolve-access-request', {'request-id': list[0]['request-id'], approve: true, role: 'viewer'});
    assert.equal((await eve.call('items.sync-shared', {'item-id': fresh.id})).role, 'viewer');
    assert.equal((await eve.call('items.get-access-info', {'item-id': fresh.id}))['has-access'], true);
    assert.deepEqual(await alice.call('items.list-access-requests', {'item-id': fresh.id}), []);
  });

  await step('people who can already read it have nothing to ask for', async () => {
    await rejects(cy.call('items.request-access', {'item-id': fresh.id, message: ''}), 400);
  });
});
