// Scoped search (original: gqi with aPd): a folder page's command "Search in
// Private…", "Search in Team…" or "Search in this folder…" opens the search
// over what that section or folder holds, at any depth, and nothing else.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/scoped-search-ui.mjs
import {BASE, api, assert, login, run, step} from './lib.mjs';

await run('scoped search', async browser => {
  const {page} = await login(browser, 'ScopeAlice');
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'scope'});
  let rpc = 0;
  const tool = async (name, args) => {
    const r = (await (await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++rpc, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const board = async (title, parent, note) => {
    const id = (await tool('create_board', {workspace_id: workspaceId, title, ...(parent ? {parent_id: parent} : {})})).id;
    await tool('add_objects', {board_id: id, objects: [{type: 'sticky', x: 0, y: 0, text: note}]});
    return id;
  };
  const folder = (await tool('create_folder', {workspace_id: workspaceId, title: 'Projects'})).id;
  const inner = await board('Inner plan', folder, 'needle inside');
  await board('Outer plan', null, 'needle outside');
  const {'section-id': teamSection} = await api(page, 'team.create', {'workspace-id': workspaceId, name: 'Design'});
  await board('Team plan', teamSection, 'needle team');

  const popup = page.locator('#search-views-popup');
  const field = popup.getByRole('searchbox');
  const command = async title => {
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.locator('input:focus').fill(title);
    await page.waitForTimeout(500);
    await page.keyboard.press('Enter');
    await popup.waitFor({timeout: 5000}).catch(async e => { console.log((await page.locator('body').innerText()).slice(0, 800)); throw e; });
  };
  const found = async q => {
    await field.fill(q);
    await page.waitForTimeout(400);
    return popup.innerText();
  };
  const open = async id => {
    await page.goto(`${BASE}/?item=${id}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.waitForTimeout(800);
  };

  await step('"Search in Private…" searches the person\'s own section, not a team\'s', async () => {
    await open((await api(page, 'items.get', {'item-id': folder}))['parent-id']);
    await command('Search in Private…');
    assert.equal(await field.getAttribute('placeholder'), 'Search in Private');
    assert.equal(await popup.locator('[data-wc="search-tab-everything"]').innerText(), 'Private');
    const text = await found('needle');
    assert.match(text, /needle inside/);
    assert.match(text, /needle outside/);
    assert.doesNotMatch(text, /needle team/);
    assert.match(await found('plan'), /Inner plan[\s\S]*Outer plan|Outer plan[\s\S]*Inner plan/);
    await page.keyboard.press('Escape');
  });

  await step('"Search in this folder…" searches only what the folder holds', async () => {
    await open(folder);
    await command('Search in this folder…');
    assert.equal(await field.getAttribute('placeholder'), 'Search in this folder');
    const text = await found('needle');
    assert.match(text, /needle inside/);
    assert.doesNotMatch(text, /needle outside|needle team/);
    const boards = await found('plan');
    assert.match(boards, /Inner plan/);
    assert.doesNotMatch(boards, /Outer plan|Team plan/);
    await page.keyboard.press('Escape');
  });

  await step('"Search in Team…" searches the team\'s section', async () => {
    await open(teamSection);
    await command('Search in Team…');
    const text = await found('needle');
    assert.match(text, /needle team/);
    assert.doesNotMatch(text, /needle inside|needle outside/);
    await page.keyboard.press('Escape');
  });

  await step('the workspace search is unchanged', async () => {
    await open(inner);
    await page.keyboard.press('Control+j');
    await popup.waitFor();
    assert.equal(await field.getAttribute('placeholder'), 'Search workspace');
    const text = await found('needle');
    for (const t of ['needle inside', 'needle outside', 'needle team']) assert.match(text, new RegExp(t));
  });
});
