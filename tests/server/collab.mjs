// Two people in one workspace: one adds a sticky note and types, the other
// sees it live; presence cursors; everything is still there after a reload.
//
//   node tests/server/collab.mjs        (needs a server: see tests/server/lib.mjs)
import {BASE, api, assert, editing, login, objects, ready, run, step, tool, waitFor} from './lib.mjs';

await run('collaboration', async browser => {
  const alice = await login(browser, 'Alice');
  let bob;

  await step('Alice invites Bob, Bob joins through the invite link', async () => {
    const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
    const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite',
      {'workspace-id': workspaceId, email: `bob@test.dev`});
    bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
    assert.equal(await bob.page.evaluate(() => window.__boards.workspaceId()), workspaceId);
    // Bob opens the board Alice is on.
    const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
    await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === boardId,
      {message: 'Bob on the same board'});
  });

  await step('Alice adds a sticky note and types; Bob sees it live', async () => {
    await alice.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(alice.page, 'Sticky note');
    await alice.page.mouse.click(700, 450);
    await editing(alice.page);
    await alice.page.keyboard.type('Hello from Alice');
    await waitFor(async () => (await objects(bob.page)).some(o => o.type === 'simple-note' && o.text.includes('Hello from Alice')),
      {message: 'the sticky with its text on Bob\'s board'}).catch(async e => {
      console.log('Alice:', await objects(alice.page), 'Bob:', await objects(bob.page));
      throw e;
    });
    await alice.page.keyboard.press('Escape');
    const sticky = (await objects(bob.page)).find(o => o.text.includes('Hello from Alice'));
    assert.ok(sticky.rendered, 'the sticky is rendered on Bob\'s canvas');
  });

  await step('Bob edits too: his sticky appears for Alice', async () => {
    await bob.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(bob.page, 'Sticky note');
    await bob.page.mouse.click(400, 300);
    await editing(bob.page);
    await bob.page.keyboard.type('Hi Alice');
    await bob.page.keyboard.press('Escape');
    await waitFor(async () => (await objects(alice.page)).some(o => o.text.includes('Hi Alice')),
      {message: 'Bob\'s sticky on Alice\'s board'});
  });

  await step('presence: Alice\'s cursor shows on Bob\'s board with her name', async () => {
    for (let i = 0; i < 10; i++) await alice.page.mouse.move(500 + i * 20, 500 + i * 5);
    await waitFor(async () => (await bob.page.evaluate(() => window.__boards.presence())).some(p => p.name === 'Alice' && p.pos),
      {message: 'Alice\'s presence at Bob'});
    await bob.page.waitForSelector('svg[data-collaborator="Alice"][opacity="1"]', {timeout: 5000});
    await bob.page.screenshot({path: 'target/server-tests/collab-bob.png'}).catch(() => {});
  });

  await step('a reload keeps everything', async () => {
    await bob.page.reload();
    await ready(bob.page);
    await waitFor(() => bob.page.evaluate(() => window.__boards.openRooms().length > 0), {message: 'Bob\'s board\'s room open'});
    const texts = (await objects(bob.page)).filter(o => !o.deleted).map(o => o.text);
    assert.ok(texts.some(t => t.includes('Hello from Alice')), `after reload: ${texts}`);
    assert.ok(texts.some(t => t.includes('Hi Alice')), `after reload: ${texts}`);
  });

  await step('an agent adds a sticky through MCP: it shows up rendered for both', async () => {
    const {token} = await api(alice.page, 'account.create-api-token', {name: 'test agent'});
    const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call',
        params: {name: 'add_objects', arguments: {board_id: boardId, objects: [{type: 'sticky', x: 900, y: 120, text: 'From the agent'}]}}})});
    const body = await res.json();
    assert.ok(!body.result?.isError, JSON.stringify(body));
    for (const who of [alice, bob]) {
      await waitFor(async () => (await objects(who.page)).some(o => o.text.includes('From the agent') && o.rendered),
        {message: `the agent's sticky, rendered, at ${who.name}`});
    }
  });

  await step('edits made while disconnected sync after reconnecting', async () => {
    await bob.page.evaluate(() => window.__boards.dropConnection());
    // Bob draws a sticky while his socket is down; Alice adds one meanwhile.
    await tool(bob.page, 'Sticky note');
    await bob.page.mouse.click(400, 650);
    await editing(bob.page);
    await bob.page.keyboard.type('Written offline');
    await bob.page.keyboard.press('Escape');
    await tool(alice.page, 'Sticky note');
    await alice.page.mouse.click(1000, 650);
    await editing(alice.page);
    await alice.page.keyboard.type('Missed by Bob');
    await alice.page.keyboard.press('Escape');
    await waitFor(async () => (await objects(alice.page)).some(o => o.text.includes('Written offline')),
      {timeout: 15000, message: 'Bob\'s offline sticky at Alice'}).catch(async e => {
      console.log('Bob connected:', await bob.page.evaluate(() => window.__boards.connected()), 'Bob:', await objects(bob.page));
      await bob.page.screenshot({path: 'target/server-tests/offline-bob.png'});
      throw e;
    });
    await waitFor(async () => (await objects(bob.page)).some(o => o.text.includes('Missed by Bob')),
      {timeout: 15000, message: 'Alice\'s sticky at Bob after reconnecting'});
  });

  // A reconnected socket hears a board's changes in its room once it has asked for its rooms;
  // before that it is told of them ("changed") once a board. Bob's own write as the socket
  // opened used that up, so Alice's changes until the room was his again were never read
  // (seen as the step above failing now and then, when the rooms came late on a busy server).
  // Here his rooms are held until Alice's sticky is saved.
  await step('changes made before a reconnected socket has its rooms are read too', async () => {
    let hold = false;
    const held = [];
    await bob.ctx.routeWebSocket(/events\.sub/, ws => {
      const server = ws.connectToServer();
      ws.onMessage(m => (hold && typeof m === 'string' && m.startsWith('{"type":"rooms"')) ? held.push(() => server.send(m)) : server.send(m));
      server.onMessage(m => ws.send(m));
    });
    // (A route takes effect in pages loaded after it.)
    await bob.page.reload();
    await ready(bob.page);
    await waitFor(() => bob.page.evaluate(() => window.__boards.openRooms().length > 0), {message: 'Bob\'s board\'s room open'});
    hold = true;
    await bob.page.evaluate(() => window.__boards.dropConnection());
    await tool(bob.page, 'Sticky note');
    await bob.page.mouse.click(400, 800);
    await editing(bob.page);
    await bob.page.keyboard.type('Bob again');
    await bob.page.keyboard.press('Escape');
    await waitFor(async () => (await objects(alice.page)).some(o => o.text.includes('Bob again')), {timeout: 15000, message: 'Bob reconnected, his sticky at Alice'});
    await waitFor(() => held.length > 0, {message: 'Bob asks for his rooms'});
    await tool(alice.page, 'Sticky note');
    await alice.page.mouse.click(1000, 800);
    await editing(alice.page);
    await alice.page.keyboard.type('Before the room');
    await alice.page.keyboard.press('Escape');
    await waitFor(() => alice.page.evaluate(() => !window.__boards.saving()), {message: 'Alice\'s sticky saved'});
    hold = false;
    held.forEach(send => send());
    await waitFor(async () => (await objects(bob.page)).some(o => o.text.includes('Before the room')),
      {timeout: 15000, message: 'Alice\'s sticky at Bob once his room is open'});
  });

  await step('deleting is live too', async () => {
    const id = (await objects(alice.page)).find(o => o.text.includes('Hi Alice')).id;
    // Select Bob's sticky on Alice's side and delete it.
    await alice.page.mouse.click(400, 300);
    await alice.page.waitForTimeout(200);
    await alice.page.keyboard.press('Delete');
    await waitFor(async () => (await objects(bob.page)).some(o => o.id === id && o.deleted),
      {message: 'the deletion at Bob'});
  });

  await step('boards and folders: created, renamed and opened by the other person', async () => {
    const tree = page => page.evaluate(() => window.__boards.tree());
    const page = alice.page;
    await page.keyboard.press('ControlOrMeta+e');
    await page.locator('[data-wc=shared-section]').getByRole('link').first().click();
    await page.getByRole('button', {name: '+ New folder'}).click();
    await waitFor(async () => (await tree(bob.page)).some(i => i.type === 'folder'), {message: 'the new folder at Bob'});
    await page.locator('[data-wc=shared-section]').getByRole('link').first().click();
    await page.getByRole('button', {name: '+ New Board'}).click();
    await page.waitForTimeout(800);
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('Roadmap');
    await page.keyboard.press('Enter');
    const board = await waitFor(async () => (await tree(bob.page)).find(i => i.type === 'file' && i.title === 'Roadmap'),
      {message: 'the renamed board at Bob'});
    // Bob opens it from his sidebar.
    await bob.page.keyboard.press('ControlOrMeta+e');
    await bob.page.locator('[id^=navbar]').getByRole('link', {name: 'Roadmap'}).first().click();
    await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === board.id,
      {message: 'Bob on the new board'});
  });

  // A doc is its file and an item for each block, so two people typing in
  // different blocks of one doc merge, each block as its own item.
  await step('two people edit one doc: its blocks merge one by one', async () => {
    const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
    const {token} = await api(alice.page, 'account.create-api-token', {name: 'doc agent'});
    const mcp = async (name, args) => {
      const res = await fetch(`${BASE}/mcp`, {method: 'POST',
        headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
      const body = await res.json();
      assert.ok(!body.result?.isError, JSON.stringify(body));
      return body.result.structuredContent;
    };
    const doc = await mcp('create_doc', {workspace_id: workspaceId, title: 'Shared doc', blocks: ['Alpha', 'Beta', 'Gamma']});
    const ALPHABET = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
    let n = BigInt('0x' + doc.id.replace(/-/g, ''));
    let short = '';
    while (n > 0n) { short = ALPHABET[Number(n % 58n)] + short; n /= 58n; }
    const route = `${BASE}/shared-doc-${short}`;
    for (const who of [alice, bob]) {
      await who.page.goto(route);
      await ready(who.page);
      await who.page.locator('[data-wc=page-viewport] [data-block-id]', {hasText: 'Gamma'}).waitFor();
    }
    const block = (who, text) => who.page.locator('[data-wc=page-viewport] [data-block-id]', {hasText: text}).first();
    const texts = async () => (await mcp('get_doc', {doc_id: doc.id})).blocks.map(b => b.text);
    // They type into different blocks at the same time.
    await block(alice, 'Alpha').click();
    await alice.page.keyboard.press('End');
    await block(bob, 'Gamma').click();
    await bob.page.keyboard.press('End');
    await Promise.all([alice.page.keyboard.type(' by Alice'), bob.page.keyboard.type(' by Bob')]);
    await waitFor(async () => { const t = await texts(); return t.includes('Alpha by Alice') && t.includes('Gamma by Bob'); },
      {message: 'both edits on the server'}).catch(async e => { console.log('on the server:', await texts()); throw e; });
    // Each sees the other's words in the doc, and the block nobody touched is as it was.
    for (const who of [alice, bob]) {
      await waitFor(async () => {
        const text = await who.page.locator('[data-wc=page-viewport]').innerText();
        return text.includes('Alpha by Alice') && text.includes('Gamma by Bob') && text.includes('Beta');
      }, {message: `both edits in ${who.name}'s doc`});
    }
    // The blocks are items of their own on the server.
    const items = await api(alice.page, 'items.list', {'parent-id': doc.id});
    const blocks = items.filter(i => i['item-type'] === 'block' && !i.deleted);
    assert.equal(blocks.length, 4, `three blocks and the empty one the doc ends with: ${blocks.length}`);
    const file = (await mcp('get_object', {item_id: doc.id})).data;
    assert.equal(file[':content'], undefined, 'the doc\'s file has no :content');
    assert.equal(file[':title'], 'Shared doc');
    // Each sees where the other has the caret, and what is selected.
    await block(alice, 'Beta').click();
    await alice.page.keyboard.press('End');
    await alice.page.keyboard.press('Shift+Home');
    await waitFor(async () => (await bob.page.locator('[data-wc=doc-caret]').allInnerTexts()).some(t => /Alice/.test(t)),
      {message: 'Alice\'s caret in Bob\'s doc'});
    await waitFor(async () => (await bob.page.locator('[data-wc=doc-presence] div[style*="opacity: 0.22"]').count()) > 0,
      {message: 'her selection shows'});
    // It goes when she leaves the doc.
    await alice.page.goto(BASE);
    await ready(alice.page);
    await waitFor(async () => (await bob.page.locator('[data-wc=doc-caret]').count()) === 0, {message: 'her caret gone'});
  });
});
