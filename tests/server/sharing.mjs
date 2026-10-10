// Sharing: a board shared with someone outside the workspace opens for them
// as a guest (read-only for a viewer, editable for an editor), live, in a
// "Shared with you" tree; links and the Share dialog make shares too.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/sharing.mjs
import {BASE, api, assert, editing, email, login, objects, run, step, tool, waitFor, choose, chosen} from './lib.mjs';

const account = page => page.evaluate(() => window.__boards.account());
const addSticky = async (token, boardId, text) => {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call',
      params: {name: 'add_objects', arguments: {board_id: boardId, objects: [{type: 'sticky', x: 100, y: 100, text}]}}})});
  assert.ok(!(await res.json()).result?.isError);
};
const texts = async page => (await objects(page)).filter(o => !o.deleted).map(o => o.text);

await run('sharing', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  const {token} = await api(page, 'account.create-api-token', {name: 'share'});
  await addSticky(token, boardId, 'Shared note');
  await waitFor(async () => (await objects(page)).length === 1, {message: 'the note at Alice'});
  let bob;

  await step('a board shared with a viewer opens for them as a guest, read-only, live', async () => {
    await api(page, 'items.share', {'item-id': boardId, email: email('Bob'), role: 'viewer'});
    bob = await login(browser, 'Bob', `/?item=${boardId}`);
    const info = await account(bob.page);
    assert.equal(await bob.page.evaluate(() => window.__boards.selectedId()), boardId);
    assert.equal(info.guest, true);
    assert.equal(info.editor, false);
    await waitFor(async () => (await texts(bob.page)).includes('Shared note'), {message: 'the note at Bob'});
    assert.equal(await bob.page.locator('[aria-label="Sticky note"]').count(), 0, 'a viewer has no sticky tool');
    await addSticky(token, boardId, 'Later note');
    await waitFor(async () => (await texts(bob.page)).includes('Later note'), {message: 'the later note at Bob'});
    // The board is in the "Shared with you" tree.
    await bob.page.getByRole('link', {name: /Untitled board/}).first().waitFor();
  });

  await step('an editor guest can add to the shared board; Alice sees it', async () => {
    await api(page, 'items.share', {'item-id': boardId, email: email('Bob'), role: 'editor'});
    await bob.page.reload();
    await waitFor(() => bob.page.evaluate(() => window.__boards?.connected()), {message: 'Bob back'});
    assert.equal((await account(bob.page)).editor, true);
    await bob.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(bob.page, 'Sticky note');
    await bob.page.mouse.click(700, 500);
    await editing(bob.page);
    await bob.page.keyboard.type('From Bob');
    await bob.page.keyboard.press('Escape');
    await waitFor(async () => (await texts(page)).includes('From Bob'), {message: 'Bob\'s note at Alice'});
  });

  await step('the Share dialog makes and removes shares', async () => {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[data-wc="share-button"]').click();
    await page.locator('[data-wc="share-dialog"]').waitFor();
    // Invite: the role, then a name or email; Enter picks the one suggested, and the
    // invite dialog sends it.
    await choose(page.locator('[data-wc="share-invite-role"]'), 'commenter');
    await page.locator('[data-wc="guest-lookup"]').fill(email('Carol'));
    await page.locator('[data-wc="candidates-popover"] [data-wc="share-candidate"]', {hasText: email('Carol')}).waitFor();
    await page.locator('[data-wc="guest-lookup"]').press('Enter');
    await page.locator('[data-wc="invite-dialog"] [data-wc="invite-send"]').click();
    await waitFor(async () => (await page.locator('[data-wc="share-row"]').count()) === 2, {message: 'two shares'});
    const carol = page.locator('[data-wc="share-row"]').filter({hasText: email('Carol')});
    assert.equal(await chosen(carol.locator('[data-wc="share-role"]')), 'commenter');
    // Her role changes in place.
    await choose(carol.locator('[data-wc="share-role"]'), 'editor');
    await waitFor(async () => (await api(page, 'items.list-shares', {'item-id': boardId})).some(s => s.email === email('Carol') && s.role === 'editor'),
      {message: 'Carol an editor'});
    // Anyone with a link: the board's one address (Copy link's) opens for anyone.
    await choose(page.locator('[data-wc="share-public-access"]'), 'view');
    await waitFor(async () => (await api(page, 'items.get-public-access', {'item-id': boardId})).access === 'view', {message: 'public access on'});
    const link = await page.locator('[data-wc="share-copy-link"]').getAttribute('data-link');
    const shares = await api(page, 'items.list-shares', {'item-id': boardId});
    assert.deepEqual(shares.map(s => s.kind).sort(), ['user', 'user']);
    await choose(carol.locator('[data-wc="share-role"]'), 'remove');
    await waitFor(async () => (await page.locator('[data-wc="share-row"]').count()) === 1, {message: 'back to one'});

    // Opening its address makes the board the opener's: Dave gets it as a guest.
    const dave = await login(browser, 'Dave', new URL(link).pathname);
    await waitFor(async () => (await account(dave.page)).guest === true, {message: 'Dave a guest'});
    await waitFor(async () => (await texts(dave.page)).includes('Shared note'), {message: 'the note at Dave'});
  });

  await step('what is shared with a member of another workspace is listed in their tree', async () => {
    // Eve has her own workspace; Alice's board is shared with her.
    await api(page, 'items.share', {'item-id': boardId, email: email('Eve'), role: 'viewer'});
    const eve = await login(browser, 'Eve');
    // Open the sidebar if it is closed, then wait until the shared item shows.
    const item = eve.page.locator('[data-wc="shared-item"]').first();
    await waitFor(async () => {
      if (await item.isVisible()) return true;
      const open = eve.page.getByRole('button', {name: 'Open sidebar', exact: true});
      if (await open.isVisible().catch(() => false)) await open.click().catch(() => {});
      return false;
    }, {message: 'the shared item in Eve\'s sidebar'});
    await item.click();
    await waitFor(async () => (await account(eve.page).catch(() => ({}))).guest === true, {message: 'Eve opened it as a guest'});
  });
});
