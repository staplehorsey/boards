// The agent is findable on any server: the titlebar's sparkle ("Open Boards
// Agent", the original's rdi) shows after search for a workspace's editors,
// and opens the panel. Where the server has no AI (no ANTHROPIC_API_KEY, no
// AI_KEYS_SECRET) the panel says what turns it on: an admin reads the
// server's settings, a member to ask an admin; there is no input. Where keys
// can be brought but none is added, it offers Add an AI key (admins) and Add
// your own key.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/ai-setup-ui.mjs
// (Run it against a server without AI_KEYS_SECRET and ANTHROPIC_API_KEY for
// the first case, and one with AI_KEYS_SECRET only for the second.)
import {api, assert, login, run, step, waitFor} from './lib.mjs';
import {user} from './lib-api.mjs';

await run('ai setup', async browser => {
  const {page} = await login(browser, 'AisAnn');
  const account = await api(page, 'account.get-user');
  const button = page.locator('[data-wc="agent-button"]');
  const panel = page.locator('[data-wc="ai-sidebar"]');
  const noAi = !account['ai?'];
  console.log(`  (the server ${noAi ? 'has no AI' : account['ai-server-key?'] ? 'has a key' : 'takes keys people bring'})`);

  await step('the titlebar\'s sparkle shows, last after search, and says what it is', async () => {
    await button.waitFor();
    const after = await page.evaluate(() => {
      const agent = document.querySelector('[data-wc="agent-button"]');
      const search = document.querySelector('button[aria-label="Search"]');
      return !!search && !!(search.compareDocumentPosition(agent) & Node.DOCUMENT_POSITION_FOLLOWING);
    });
    assert.ok(after, 'after search');
    assert.equal(await button.getAttribute('aria-label'), 'Agent');
    await button.hover();
    await page.getByRole('tooltip').filter({hasText: 'Open Boards Agent'}).waitFor();
  });

  if (noAi) {
    await step('without AI on the server, the panel tells an admin what turns it on', async () => {
      await button.click();
      await panel.waitFor();
      const why = panel.locator('[data-wc="ai-no-server-key"]');
      await why.waitFor();
      assert.match(await panel.innerText(), /AI isn't set up on this server/);
      assert.match(await why.innerText(), /ANTHROPIC_API_KEY.*AI_KEYS_SECRET/s);
      assert.equal(await panel.locator('[data-wc="ai-chat-input"]').count(), 0, 'nothing to type into');
      await waitFor(async () => (await button.count()) === 0, {message: 'the sparkle hides while the panel is open'});
      await page.keyboard.press('Control+.');
      await panel.waitFor({state: 'detached'});
      await button.waitFor();
    });

    await step('a member is told to ask an admin', async () => {
      const bea = user('AisBea');
      await bea.call('account.get-user');
      const w = await page.evaluate(() => window.__boards.workspaceId());
      const {'invite-url': url} = await api(page, 'workspace.invite', {'workspace-id': w, email: bea.email, role: 'member'});
      await bea.call('workspace.accept-invitation', {token: url.split('/').pop()});
      const b = await login(browser, 'AisBea', `/?item=${await page.evaluate(() => window.__boards.selectedId())}`);
      await b.page.locator('[data-wc="agent-button"]').click();
      const why = b.page.locator('[data-wc="ai-no-server-key"]');
      await why.waitFor();
      assert.match(await why.innerText(), /Ask an admin of this workspace to set up AI/);
      await b.ctx.close();
    });
  } else if (!account['ai-server-key?']) {
    await step('with keys to bring but none added, an admin adds one, or their own', async () => {
      await button.click();
      await panel.waitFor();
      const card = panel.locator('[data-wc="ai-add-key"]');
      await card.waitFor();
      assert.match(await card.innerText(), /Add an AI key to use the agent/);
      await card.locator('[data-wc="ai-add-workspace-key"]').waitFor();
      await card.locator('[data-wc="ai-add-my-key"]').waitFor();
      await card.locator('[data-wc="ai-add-workspace-key"]').click();
      await page.getByRole('dialog', {name: 'Workspace settings'}).waitFor();
    });
  }
});
