// Offboarding: an admin names an offboarding folder; when a member leaves or
// is removed, their Private files move into a folder of their own there:
// now, after 72 hours (cancelled if they come back), or never. Until then,
// and without an offboarding folder, admins don't see them.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/offboarding.mjs
//
// Needs a server with DEV_AUTH=1.
import {boardWrite, join, rejects, user} from './lib-api.mjs';
import {assert, login, openSettings, run, step, waitFor, choose} from './lib.mjs';

const ids = list => new Set(list.map(i => i['item-id']));
const synced = async (who, w) => (await who.call('items.sync', {'workspace-id': w, since: 0})).items;
const sees = async (who, w, id) => ids(await synced(who, w)).has(id);

await run('offboarding', async browser => {
  const ann = user('OffAnn'), bob = user('OffBob'), carl = user('OffCarl'), dave = user('OffDave'), eve = user('OffEve');
  const w = await ann.workspace('Offboarding');
  for (const m of [bob, carl, dave, eve]) await join(ann, w, m, 'member');
  const section = async who => (await who.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w);
  const shared = (await section(ann))['shared-section-id'];
  const boards = {};
  for (const [name, who] of Object.entries({bob, carl, dave, eve})) {
    const b = boardWrite({parent: (await section(who))['private-section-id'], title: `${name}'s diary`});
    await who.write(w, [b.item]);
    boards[name] = b.id;
  }
  const userId = async who => (await who.call('account.get-user'))['user-id'];

  await step('without an offboarding folder, removing someone moves nothing: their files stay hidden', async () => {
    const r = await ann.call('workspace.remove-member', {'workspace-id': w, 'user-id': await userId(dave), 'offboarding-delay': 'move-now'});
    assert.equal(r.offboarding, 'off');
    assert.ok(!(await sees(ann, w, boards.dave)));
  });

  await step('only admins set the folder, which must be one every admin sees', async () => {
    await rejects(bob.call('workspace.update', {'workspace-id': w, data: {'user-offboarding': {'enabled?': true, 'parent-id': shared}}}), 403);
    await rejects(ann.call('workspace.update', {'workspace-id': w, data: {'user-offboarding': {'enabled?': true, 'parent-id': (await section(bob))['private-section-id']}}}), 400);
    await rejects(ann.call('workspace.update', {'workspace-id': w, data: {'user-offboarding': {'enabled?': true}}}), 400);
    const r = await ann.call('workspace.update', {'workspace-id': w, data: {'user-offboarding': {'enabled?': true, 'parent-id': shared}}});
    assert.equal(r.data['user-offboarding']['parent-id'], shared);
  });

  await step('removed with "Now": the files move into "<name>\'s files" in the folder, for everyone', async () => {
    const r = await ann.call('workspace.remove-member', {'workspace-id': w, 'user-id': await userId(bob), 'offboarding-delay': 'move-now'});
    assert.equal(r.offboarding, 'move-now');
    const items = await synced(ann, w);
    const folder = items.find(i => i.title === `${bob.email}'s files`);
    assert.ok(folder, 'the folder');
    assert.equal(folder['parent-id'], shared);
    assert.equal(items.find(i => i['item-id'] === boards.bob)['parent-id'], folder['item-id']);
    assert.ok(await sees(eve, w, boards.bob), 'other members too');
  });

  await step('leaving by oneself: the move waits 72 hours, and coming back cancels it', async () => {
    await carl.call('workspace.remove-member', {'workspace-id': w, 'user-id': await userId(carl)});
    const moves = await ann.call('workspace.list-offboarding-moves', {'workspace-id': w});
    const waiting = moves.find(m => m.name === carl.email && !m.done);
    assert.ok(waiting, 'a move waiting');
    const hours = (new Date(waiting.due) - Date.now()) / 3600e3;
    assert.ok(hours > 71 && hours <= 72, `due in 72 hours, not ${hours}`);
    assert.ok(!(await sees(ann, w, boards.carl)), 'still hidden meanwhile');
    await rejects(eve.call('workspace.list-offboarding-moves', {'workspace-id': w}), 403);
    await join(ann, w, carl, 'member');
    await carl.call('account.get-user');
    assert.ok(!(await ann.call('workspace.list-offboarding-moves', {'workspace-id': w})).some(m => m['move-id'] === waiting['move-id']), 'cancelled');
    assert.ok(await sees(carl, w, boards.carl), 'Carl has his files back');
    assert.ok(!(await sees(ann, w, boards.carl)));
  });

  await step('"Leave files alone" moves nothing; a waiting move can be run now by an admin', async () => {
    const r = await ann.call('workspace.remove-member', {'workspace-id': w, 'user-id': await userId(carl), 'offboarding-delay': 'leave-files'});
    assert.equal(r.offboarding, 'leave-files');
    assert.ok(!(await sees(ann, w, boards.carl)));
    const later = await ann.call('workspace.remove-member', {'workspace-id': w, 'user-id': await userId(eve), 'offboarding-delay': 'move-later'});
    assert.ok(!(await sees(ann, w, boards.eve)));
    const ran = await ann.call('workspace.run-offboarding-move', {'move-id': later['move-id']});
    assert.ok(ran['folder-id']);
    assert.ok(await sees(ann, w, boards.eve));
  });

  await step('in the app: the Security settings choose the folder; removing asks when to move the files', async () => {
    const {page} = await login(browser, 'OffUi');
    const ui = page;
    const uiW = await ui.evaluate(() => window.__boards.workspaceId());
    const frank = user('OffFrank');
    const inv = await ui.evaluate(async ([w, email]) => (await (await fetch('/api/workspace.invite', {method: 'POST', headers: {'content-type': 'application/json'},
      body: JSON.stringify({params: {'workspace-id': w, email}})})).json()), [uiW, frank.email]);
    await frank.call('workspace.accept-invitation', {token: inv['invite-url'].split('/').pop()});
    const fw = (await frank.call('account.get-user')).workspaces.find(x => x['workspace-id'] === uiW);
    const diary = boardWrite({parent: fw['private-section-id'], title: 'Frank notes'});
    await frank.write(uiW, [diary.item]);
    const dialog = await openSettings(ui, 'Workspace settings');
    await dialog.getByRole('tab', {name: 'Security'}).click();
    const card = ui.locator('[data-wc=user-offboarding]');
    await card.locator('[data-wc=offboarding-switch]').getByRole('switch').click();
    await choose(card.getByLabel('Offboarding folder'), {index: 1});
    await waitFor(async () => (await ui.evaluate(async w => {
      const r = await fetch('/api/account.get-user', {method: 'POST', headers: {'content-type': 'application/json'}, body: '{"params":{}}'});
      return (await r.json()).workspaces.find(x => x['workspace-id'] === w).data['user-offboarding']['enabled?'];
    }, uiW)) === true, {message: 'offboarding on'});
    await dialog.getByRole('tab', {name: 'People'}).click();
    await dialog.getByRole('button', {name: `Remove ${frank.email}`}).click();
    const panel = ui.locator('[data-wc=remove-member-panel]');
    await panel.getByText('When would you like to move the user\'s files?').waitFor();
    await panel.getByLabel('Now').click();
    await waitFor(() => panel.getByLabel('Now').isChecked(), {message: 'Now chosen'});
    await panel.getByRole('button', {name: 'Remove', exact: true}).click();
    await waitFor(async () => (await ui.evaluate(async ([w, id]) => {
      const r = await fetch('/api/items.get', {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify({params: {'item-id': id}})});
      return r.status;
    }, [uiW, diary.id])) === 200, {message: 'Frank\'s notes moved where the admin sees them'});
  });
});
