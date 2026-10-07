// The agent panel's saved chats, images, model choice and "Delete items?"
// (ai.chat.views): an image picked in the panel goes to the model (scaled to
// 2048 px), the model picker sets the model, a delete waits for Deny or
// "Delete 1 item", the chat menu switches chats, and another device opens
// the latest chat. The Messages API is a stub, as in ai-chat-ui.mjs.
//
//   AI_STUB_PORT=8698 BOARDS_URL=http://localhost:8697 node tests/server/ai-chat-extras-ui.mjs
import http from 'node:http';
import {assert, login, run, step, waitFor} from './lib.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

const calls = [];
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    calls.push(JSON.parse(body));
    let answer;
    try {
      answer = script.length ? script.shift()(calls.at(-1)) : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn'};
    } catch (e) {
      console.error('stub:', e.message);
      answer = {status: 500};
    }
    res.statusCode = answer.status || 200;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);

const text = t => () => ({stop_reason: 'end_turn', content: [{type: 'text', text: t}]});
const use = (name, input) => () => ({stop_reason: 'tool_use', content: [{type: 'tool_use', id: `tu_${Math.random().toString(36).slice(2)}`, name, input}]});
const pngSize = b64 => { const b = Buffer.from(b64, 'base64'); return [b.readUInt32BE(16), b.readUInt32BE(20)]; };

await run('AI chat extras UI', async browser => {
  const alice = await login(browser, 'ChatXAlice');
  const {page} = alice;
  const panel = page.locator('[data-wc="ai-sidebar"]');
  const input = page.locator('[data-wc="ai-chat-input"]');
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  const ask = async q => { await input.fill(q); await input.press('Enter'); };

  await step('an image picked in the panel goes to the model before the text, scaled to 2048 px', async () => {
    await page.keyboard.press('Control+.');
    await panel.waitFor();
    // A 3000×1500 picture, drawn in the page.
    const big = await page.evaluate(async () => {
      const c = document.createElement('canvas');
      c.width = 3000; c.height = 1500;
      const x = c.getContext('2d'); x.fillStyle = '#e33'; x.fillRect(0, 0, 3000, 1500);
      const blob = await new Promise(r => c.toBlob(r, 'image/png'));
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    });
    await page.locator('[data-wc="ai-chat-file"]').setInputFiles({name: 'sketch.png', mimeType: 'image/png', buffer: Buffer.from(big)});
    await page.locator('[data-wc="ai-attachment"][data-status="ready"]').waitFor();
    // What the model can't read is turned away.
    await page.locator('[data-wc="ai-chat-file"]').setInputFiles({name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('hi')});
    await page.getByText('File type not supported').waitFor();
    assert.equal(await page.locator('[data-wc="ai-attachment"]').count(), 1);
    script = [
      call => {
        const content = call.messages.at(-1).content;
        assert.deepEqual(content.map(c => c.type), ['image', 'text']);
        assert.equal(content[0].source.media_type, 'image/png');
        assert.deepEqual(pngSize(content[0].source.data), [2048, 1024]);
        return use('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 100, y: 100, text: 'Red sketch'}]})();
      },
      text('A red rectangle; I noted it.'),
    ];
    await ask('What is in this picture?');
    await page.locator('[data-wc="ai-message-agent"]').getByText('A red rectangle; I noted it.').waitFor();
    assert.equal(await page.locator('[data-wc="ai-attachment"]').count(), 0);
    await page.locator('[data-wc="ai-message-image"]').click();
    await page.locator('[data-wc="ai-image-view"]').waitFor();
    await page.keyboard.press('Escape');
    await page.locator('[data-wc="ai-image-view"]').waitFor({state: 'detached'});
    assert.equal(await panel.count(), 1);
  });

  await step('the model picker sets the model, and this browser keeps it', async () => {
    const picker = page.locator('[data-wc="ai-model"]');
    assert.deepEqual(await picker.locator('option').allInnerTexts(), ['Sonnet 5.5', 'Opus 5.5', 'Haiku 4.5']);
    assert.equal(calls.at(-1).model, 'claude-sonnet-5-5');
    await picker.selectOption('claude-haiku-4-5');
    script = [text('Fast answer.')];
    await ask('Quick one');
    await page.getByText('Fast answer.').waitFor();
    assert.equal(calls.at(-1).model, 'claude-haiku-4-5');
  });

  const sticky = async () => (await page.evaluate(() => window.__boards.objects())).find(o => o.text === 'Red sketch' && !o.deleted);

  await step('a delete waits for the person: Deny keeps it, "Delete 1 item" removes it', async () => {
    const dialog = page.locator('[data-wc="mcp-confirm"]');
    const id = (await sticky()).id;
    script = [use('delete_objects', {board_id: boardId, ids: [id], reason: 'The sketch is noted elsewhere.'})];
    await ask('Remove the sketch note');
    await dialog.waitFor();
    const shown = await dialog.innerText();
    for (const t of ['Delete items?', 'The sketch is noted elsewhere.', 'This will delete 1 item:', 'Red sketch', 'This can be undone.',
      'Deny', 'Always Allow', 'Delete 1 item']) assert.ok(shown.includes(t), `${t} in ${shown}`);
    assert.equal(await page.locator('[data-wc="ai-chat-thinking"]').innerText(), 'Waiting for your answer…');
    script = [call => {
      assert.equal(call.messages.at(-1).content[0].content, 'Cancelled by user.');
      return text('Kept it.')();
    }];
    await page.locator('[data-wc="mcp-deny"]').click();
    await dialog.waitFor({state: 'detached'});
    await page.getByText('Kept it.').waitFor();
    assert.ok(await sticky());

    script = [use('delete_objects', {board_id: boardId, ids: [id]}), text('Removed.')];
    await ask('Remove it now');
    await dialog.waitFor();
    await page.locator('[data-wc="mcp-confirm-button"]').click();
    await page.getByText('Removed.').waitFor();
    await waitFor(async () => !(await sticky()), {message: 'the sticky deleted'});
  });

  await step('the chat menu lists the chats and opens one; New chat starts another', async () => {
    await page.locator('[data-wc="ai-chat-new"]').click();
    script = [text('Second chat answer.')];
    await ask('A second chat');
    await page.getByText('Second chat answer.').waitFor();
    await page.locator('[data-wc="ai-chat-title"]').click();
    const menu = page.locator('[data-wc="ai-chat-menu"]');
    await menu.waitFor();
    assert.match(await menu.innerText(), /Today/);
    const rows = await menu.locator('[data-wc="ai-chat-menu-item"]').allInnerTexts();
    assert.deepEqual(rows, ['New chat', 'A second chat', 'What is in this picture?']);
    await menu.getByText('What is in this picture?').click();
    await page.getByText('Removed.').waitFor();
    assert.equal(await page.locator('[data-wc="ai-chat-title"]').innerText(), 'What is in this picture?');
    assert.equal(await page.locator('[data-wc="ai-message-image"]').count(), 1);
  });

  await step('another device opens the latest chat', async () => {
    const other = await login(browser, 'ChatXAlice');
    await other.page.keyboard.press('Control+.');
    await other.page.locator('[data-wc="ai-sidebar"]').waitFor();
    await other.page.getByText('Second chat answer.').waitFor();
    assert.equal(await other.page.locator('[data-wc="ai-chat-title"]').innerText(), 'A second chat');
    // This browser reopens the chat it had open.
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected());
    await page.keyboard.press('Control+.');
    await page.getByText('Removed.').waitFor();
    assert.equal(await page.locator('[data-wc="ai-model"]').inputValue(), 'claude-haiku-4-5');
    await other.ctx.close();
  });
});
stub.close();
