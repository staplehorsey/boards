// The preview card of a mentioned board or doc (original: preview-ref,
// item-hover-preview): resting the pointer on a mention in a doc or on the
// canvas shows the item's preview above it after a moment, and it goes when
// the pointer leaves; a click on it opens the item.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/ref-preview-ui.mjs
import {BASE, api, assert, login, run, step, waitFor} from './lib.mjs';

await run('mention previews', async browser => {
  const {page} = await login(browser, 'PreviewAlice');
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'preview'});
  let rpc = 0;
  const tool = async (name, args) => {
    const r = (await (await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++rpc, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const target = (await tool('create_board', {workspace_id: workspaceId, title: 'Zebra board'})).id;
  await tool('add_objects', {board_id: target, objects: [{type: 'sticky', x: 0, y: 0, text: 'Inside the zebra board'}]});
  const notes = (await tool('create_doc', {workspace_id: workspaceId, title: 'Yak notes', blocks: ['First line of the yak notes', 'Second line']})).id;
  const doc = (await tool('create_doc', {workspace_id: workspaceId, title: 'Mentions', blocks: ['Start']})).id;
  const card = page.locator('[data-wc="ref-preview"]');
  const open = async id => {
    await page.goto(`${BASE}/?item=${id}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.waitForTimeout(1000);
  };
  const mention = async name => {
    await page.keyboard.type(` @${name.slice(0, 5)}`);
    await page.getByText(name).last().waitFor();
    await page.keyboard.press('Enter');
  };

  await step('in a doc: a board mention shows the board, a doc mention its first lines', async () => {
    await open(doc);
    await page.getByText('Start', {exact: true}).click();
    await page.keyboard.press('End');
    await mention('Zebra board');
    await mention('Yak notes');
    const mentions = page.locator('[data-wc="mention"]');
    await waitFor(async () => (await mentions.count()) === 2, {message: 'two mentions'});
    await page.mouse.move(5, 5);
    await mentions.nth(0).hover();
    await card.waitFor();
    await card.locator('[data-wc="ref-preview-board"]').waitFor();
    const box = await card.boundingBox(), anchor = await mentions.nth(0).boundingBox();
    assert.equal(Math.round(box.width), 300);
    assert.equal(Math.round(box.height), 157);
    assert.ok(box.y + box.height <= anchor.y, 'above the mention');
    await page.mouse.move(5, 5);
    await card.waitFor({state: 'detached'});
    await mentions.nth(1).hover();
    await card.locator('[data-wc="ref-preview-doc"]').waitFor();
    assert.match(await card.innerText(), /Yak notes[\s\S]*First line of the yak notes/);
    await page.mouse.move(5, 5);
    await card.waitFor({state: 'detached'});
  });

  await step('the card stays while the pointer moves onto it, and a click opens the item', async () => {
    const m = page.locator('[data-wc="mention"]').nth(0);
    await m.hover();
    await card.waitFor();
    const box = await card.boundingBox();
    await page.mouse.move(box.x + 150, box.y + box.height - 5, {steps: 4});
    await page.waitForTimeout(400);
    assert.equal(await card.count(), 1);
    await card.click();
    await waitFor(async () => (await page.evaluate(() => window.__boards.selectedId())) === target, {message: 'the board open'});
    await card.waitFor({state: 'detached'});
  });

  await step('on the canvas: a mention in a sticky shows the preview', async () => {
    const board = (await tool('create_board', {workspace_id: workspaceId, title: 'Canvas'})).id;
    await tool('add_objects', {board_id: board, objects: [{type: 'sticky', x: 0, y: 0, width: 300, height: 300, text: 'See'}]});
    await open(board);
    const canvas = page.locator('canvas').first();
    const cb = await canvas.boundingBox();
    await page.mouse.dblclick(cb.x + cb.width / 2, cb.y + cb.height / 2);
    await page.waitForTimeout(300);
    await page.keyboard.press('Control+End');
    await mention('Zebra board');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await page.mouse.click(cb.x + 10, cb.y + 10);
    await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).some(o => /Zebra board/.test(o.text)),
      {message: 'the mention in the sticky'});
    await page.waitForTimeout(800);
    // The mention is on the sticky's first line, after "See": sweep the pointer along it.
    let shown = false;
    for (let dy = -140; dy <= -95 && !shown; dy += 5) {
      for (let dx = -60; dx <= 100 && !shown; dx += 40) {
        await page.mouse.move(cb.x + cb.width / 2 + dx, cb.y + cb.height / 2 + dy);
        await page.waitForTimeout(450);
        shown = (await card.count()) === 1;
      }
    }
    assert.ok(shown, 'a preview over the mention');
    await card.locator('[data-wc="ref-preview-board"]').waitFor();
  });
});
