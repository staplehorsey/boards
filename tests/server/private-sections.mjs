// Each member's private section: only they see what is in it, in the sync,
// item reads, the live socket and mentions; admins too see nothing of it
// (only an offboarding reaches it). The workspace's shared section is
// everyone's; the first board of a new workspace goes there.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/private-sections.mjs
//
// Needs a server with DEV_AUTH=1.
import {assert, boardWrite, join, rejects, user, uuid} from './lib-api.mjs';
import {login, run, step, waitFor} from './lib.mjs';

const ids = list => new Set(list.map(i => i['item-id']));

await run('private sections', async browser => {
  const ann = user('PrivAnn'), bob = user('PrivBob'), cat = user('PrivCat');
  const w = await ann.workspace('Private test');
  await join(ann, w, bob, 'member');
  await join(ann, w, cat, 'admin');
  const ws = async who => (await who.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w);
  let annW, bobW, catW, secret;

  await step('each member has their own private section and sees the shared one', async () => {
    annW = await ws(ann); bobW = await ws(bob); catW = await ws(cat);
    for (const x of [annW, bobW, catW]) {
      assert.ok(x['private-section-id'], 'a private section');
      assert.equal(x['shared-section-id'], annW['shared-section-id'], 'one shared section');
    }
    assert.equal(new Set([annW, bobW, catW].map(x => x['private-section-id'])).size, 3);
    // Asking again doesn't make another.
    assert.equal((await ws(bob))['private-section-id'], bobW['private-section-id']);
  });

  await step('a board in Bob\'s private section is his alone: not Ann\'s, not the admin\'s', async () => {
    secret = boardWrite({parent: bobW['private-section-id'], title: 'Diary'});
    const shared = boardWrite({parent: bobW['shared-section-id'], title: 'Plans'});
    await bob.write(w, [secret.item, shared.item]);
    const mine = ids((await bob.call('items.sync', {'workspace-id': w, since: 0})).items);
    assert.ok(mine.has(secret.id) && mine.has(bobW['private-section-id']));
    for (const other of [ann, cat]) {
      const seen = ids((await other.call('items.sync', {'workspace-id': w, since: 0})).items);
      assert.ok(seen.has(shared.id), 'the shared board');
      assert.ok(!seen.has(secret.id) && !seen.has(bobW['private-section-id']), 'nothing of Bob\'s private section');
      const since = ids((await other.call('items.sync', {'workspace-id': w, since: 1})).items);
      assert.ok(!since.has(secret.id), 'nor in a later sync');
    }
  });

  await step('others can\'t read, write into or move things out of it', async () => {
    await rejects(ann.call('items.get', {'item-id': secret.id}), 403);
    await rejects(cat.call('items.list', {'parent-id': bobW['private-section-id']}), 403);
    // The workspace's top level lists no one else's private section.
    const top = ids(await ann.call('items.list', {'parent-id': w}));
    assert.ok(top.has(annW['private-section-id']) && !top.has(bobW['private-section-id']));
    await rejects(ann.write(w, [{...secret.item, title: 'Mine now'}]), 403);
    await rejects(cat.write(w, [boardWrite({parent: bobW['private-section-id'], title: 'Planted'}).item]), 403);
    await rejects(cat.write(w, [{...secret.item, 'parent-id': catW['private-section-id']}]), 403);
    // Bob moves it to the shared section himself: then everyone sees it.
    await bob.write(w, [{...secret.item, 'parent-id': bobW['shared-section-id']}]);
    assert.ok(ids((await ann.call('items.sync', {'workspace-id': w, since: 0})).items).has(secret.id));
    await bob.write(w, [{...secret.item, 'parent-id': bobW['private-section-id']}]);
    assert.ok(!ids((await ann.call('items.sync', {'workspace-id': w, since: 0})).items).has(secret.id));
  });

  await step('a member who leaves keeps their section hidden; coming back finds it again', async () => {
    await bob.call('workspace.remove-member', {'workspace-id': w, 'user-id': (await bob.call('account.get-user'))['user-id']});
    for (const other of [ann, cat]) {
      assert.ok(!ids((await other.call('items.sync', {'workspace-id': w, since: 0})).items).has(secret.id));
    }
    await join(ann, w, bob, 'member');
    const again = await ws(bob);
    assert.equal(again['private-section-id'], bobW['private-section-id']);
    assert.ok(ids((await bob.call('items.sync', {'workspace-id': w, since: 0})).items).has(secret.id));
  });

  await step('a new workspace\'s sections: the creator\'s private one and the shared one', async () => {
    const w2 = await cat.workspace('Fresh');
    const x = (await cat.call('account.get-user')).workspaces.find(y => y['workspace-id'] === w2);
    assert.ok(x['private-section-id'] && x['shared-section-id'] && x['private-section-id'] !== x['shared-section-id']);
    await rejects(cat.call('items.get', {'item-id': uuid()}), 404);
  });

  await step('the sidebar shows Private and the workspace\'s shared section; the first board is shared', async () => {
    const {page} = await login(browser, 'PrivUi');
    await page.locator('[data-wc=private-section]').getByText('Private').waitFor();
    const shared = page.locator('[data-wc=shared-section]');
    await shared.waitFor();
    const placed = await page.evaluate(() => {
      const id = window.__boards.selectedId();
      return window.__boards.tree().find(i => i.id === id || i['item-id'] === id);
    });
    assert.ok(placed, 'the first board is in the tree');
    await shared.getByText('Untitled board').waitFor();
  });

  await step('live: a board Bob puts in his private section never reaches Ann\'s open page', async () => {
    const annMember = user('PrivLive');
    const {page} = await login(browser, 'PrivLiveUi');
    const w3 = await page.evaluate(() => window.__boards.workspaceId());
    const inv = await page.evaluate(async ([w, email]) => (await (await fetch('/api/workspace.invite', {method: 'POST',
      headers: {'content-type': 'application/json'}, body: JSON.stringify({params: {'workspace-id': w, email}})})).json()), [w3, annMember.email]);
    await annMember.call('workspace.accept-invitation', {token: inv['invite-url'].split('/').pop()});
    const mine = (await annMember.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w3);
    const hidden = boardWrite({parent: mine['private-section-id'], title: 'Hidden live'});
    const open = boardWrite({parent: mine['shared-section-id'], title: 'Open live'});
    await annMember.write(w3, [hidden.item]);
    await annMember.write(w3, [open.item]);
    const tree = () => page.evaluate(() => window.__boards.tree().map(i => i.title));
    await waitFor(async () => (await tree()).includes('Open live'), {message: 'the shared board arrives live'});
    assert.ok(!(await tree()).includes('Hidden live'), 'the private one never does');
  });
});
