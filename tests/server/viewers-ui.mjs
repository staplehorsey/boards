// Viewer presence in the titlebar: the other people on a board show as
// avatars with the follow menu, and following one moves your view where
// theirs goes, until you move it yourself.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/viewers-ui.mjs
import {BASE, assert, email, login, run, step, waitFor} from './lib.mjs';

await run('viewers UI', async browser => {
  const alice = await login(browser, 'ViewAlice');
  const a = alice.page;
  const boardId = await a.evaluate(() => window.__boards.selectedId());
  const {'invite-url': url} = await a.evaluate(async addr => {
    const w = window.__boards.workspaceId();
    const r = await fetch('/api/workspace.invite', {method: 'POST', headers: {'content-type': 'application/json'},
      body: JSON.stringify({params: {'workspace-id': w, email: addr, role: 'member'}})});
    return r.json();
  }, email('ViewBob'));
  let bob, b;
  const zoomOf = p => p.getByText(/^\d+%$/).first().innerText();

  await step('nobody else is on the board at first', async () => {
    assert.equal(await a.locator('[data-wc="viewers"]').count(), 0);
  });

  await step('Bob opens the board and Alice sees his avatar and who is online', async () => {
    // Bob joins Alice's workspace through the invitation: he is on its first board.
    bob = await login(browser, 'ViewBob', new URL(url).pathname);
    b = bob.page;
    await waitFor(async () => (await b.evaluate(() => window.__boards.selectedId())) === boardId, {message: 'Bob on the board'});
    await a.locator('[data-wc="viewers"]').waitFor({timeout: 45000});
    assert.equal(await a.locator('[data-wc="viewers"]').getAttribute('aria-label'), 'ViewBob is online');
    await a.locator('[data-wc="viewers"] span[title="ViewBob is viewing"]').waitFor();
  });

  await step('the menu lists you and Bob, with a Follow button', async () => {
    await a.locator('[data-wc="viewers"]').click();
    const menu = a.locator('[data-wc="viewers-menu"]');
    await menu.waitFor();
    assert.match(await menu.innerText(), /You \(ViewAlice\)/);
    assert.match(await menu.locator('[data-wc="viewer-row"]').innerText(), /ViewBob/);
    await menu.getByRole('button', {name: 'Follow ViewBob'}).click();
    await menu.getByRole('button', {name: 'Stop following ViewBob'}).waitFor();
    // The board says whom the view follows.
    const badge = a.locator('[data-wc="following-badge"]');
    await badge.waitFor();
    assert.match(await badge.innerText(), /Following[\s\S]*ViewBob/);
  });

  await step('Bob zooms and Alice\'s view goes with him', async () => {
    const before = await zoomOf(a);
    await b.mouse.move(700, 400);
    await b.keyboard.press('=');
    await waitFor(async () => (await zoomOf(b)) !== before, {message: 'Bob zoomed'});
    await waitFor(async () => (await zoomOf(a)) === (await zoomOf(b)), {message: 'Alice to follow the zoom'});
  });

  await step('moving her own view stops the following', async () => {
    await a.keyboard.press('Escape');
    await a.mouse.move(700, 400);
    await a.keyboard.press('-');
    await waitFor(async () => (await zoomOf(a)) !== (await zoomOf(b)), {message: 'Alice to move away from Bob'});
    await a.locator('[data-wc="viewers"]').click();
    await a.locator('[data-wc="viewers-menu"]').getByRole('button', {name: 'Follow ViewBob'}).waitFor();
    assert.equal(await a.locator('[data-wc="following-badge"]').count(), 0, 'the badge goes with the following');
  });

  await step('an anonymous visitor of a public link shows as an animal, the same for everyone', async () => {
    await a.evaluate(async id => {
      await fetch('/api/items.set-public-access', {method: 'POST', headers: {'content-type': 'application/json'},
        body: JSON.stringify({params: {'item-id': id, access: 'view'}})});
    }, boardId);
    const url = new URL(await a.evaluate(() => window.__boards.selectedUrl()), BASE);
    const ctx = await browser.newContext();
    const v = await ctx.newPage();
    try {
      await v.goto(url.href);
      await waitFor(async () => (await a.locator('[data-wc="viewers"] span[title^="Anonymous "]').count()) > 0,
                    {message: 'the visitor\'s avatar', timeout: 45000});
      const title = await a.locator('[data-wc="viewers"] span[title^="Anonymous "]').first().getAttribute('title');
      const animal = title.replace(/ is viewing$/, '');
      assert.match(animal, /^Anonymous [A-Z][a-z]+$/);
      assert.ok((await a.locator('[data-wc="viewers"]').getAttribute('aria-label')).includes(animal), 'who is online names it');
      // Bob sees the same animal; the visitor sees itself as it in the menu.
      await waitFor(async () => (await b.locator(`[data-wc="viewers"] span[title="${animal} is viewing"]`).count()) > 0, {message: 'Bob sees it too'});
      await v.locator('[data-wc="viewers"]').click();
      await v.locator('[data-wc="viewer-self"]').getByText(`You (${animal})`).waitFor();
    } finally {
      await ctx.close();
    }
  });

  await step('when Bob leaves the avatar goes', async () => {
    await bob.ctx.close();
    await a.locator('[data-wc="viewers"]').waitFor({state: 'detached', timeout: 15000});
  });
});
