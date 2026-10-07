// The agent and a selected sequence diagram in the app: with the diagram
// selected, the chat tells the agent so (selected-ids); it reads the diagram
// (sequence_diagram_read) and adds a participant and a message
// (sequence_diagram_edit), and the open board lays the diagram out and draws
// it again with them. The Messages API is a stub that plays the model.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8850 node tests/server/ai-sequence-ui.mjs
//   (the server with ANTHROPIC_API_KEY=test-key, ANTHROPIC_BASE_URL=http://127.0.0.1:8851)
import http from 'node:http';
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

let script = [];
const checks = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    const call = {body: JSON.parse(body)};
    let answer;
    try {
      answer = script.length ? script.shift()(call) : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn'};
    } catch (e) {
      checks.push(e.message);
      answer = {content: [{type: 'text', text: 'stub check failed'}], stop_reason: 'end_turn'};
    }
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);
stub.unref();

const tool = (id, name, input) => ({stop_reason: 'tool_use', content: [{type: 'tool_use', id, name, input}]});
const resultOf = call => {
  const r = call.body.messages.at(-1).content.find(c => c.type === 'tool_result');
  if (r.is_error) throw new Error(`tool error: ${r.content}`);
  return JSON.parse(typeof r.content === 'string' ? r.content : r.content.map(c => c.text).join(''));
};

await run('agent and a selected sequence diagram', async browser => {
  const {page} = await login(browser, 'SeqUiAnn');
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const board = await page.evaluate(() => window.__boards.tree().find(i => i.type === 'file').id);
  const {token} = await api(page, 'account.create-api-token', {name: 'seq'});
  const mcp = async (name, args) => (await (await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})})).json()).result.structuredContent;
  const sd = (await mcp('add_objects', {board_id: board, objects: [{type: 'sequence_diagram', x: 100, y: 100,
    participants: ['Client', 'Server'], events: [{from: 'Client', to: 'Server', text: 'GET'}]}]})).ids[0];
  const diagram = async () => (await objects(page)).find(o => o.id === sd);
  let before;

  await step('the board draws the diagram; it is selected', async () => {
    await page.goto(`${BASE}/?item=${board}`);
    await waitFor(() => page.evaluate(() => window.__boards?.connected()), {message: 'the app'});
    await waitFor(async () => (await diagram())?.rendered, {message: 'the diagram drawn', timeout: 20000});
    before = (await diagram()).rect;
    // The viewport (its zoom, offset and selection), as the app keeps it.
    const viewport = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, db = c.deref($CLJS.uni.flow.app_db);
      const board = c.get(db, c.keyword('items.state.select', 'selected-item-id'));
      const vp = c.first(c.vals(c.get_in(db, c.vector(c.keyword('items'), board, c.keyword('woc'), c.keyword('viewports')))));
      return {data: c.clj__GT_js(vp), text: c.pr_str(vp)};
    });
    // Select it: a click on its first participant's header (canvas → screen), once
    // the first-run tour, which would take the click, is out of the way.
    await waitFor(async () => {
      const tour = page.getByText('Skip tour');
      if (await tour.isVisible().catch(() => false)) await tour.click().catch(() => {});
      const {data} = await viewport();
      const z = data.zoom || 1;
      await page.mouse.click(data['viewport-rect'].x + (before.x + 50 - data['stage-offset'].x) / z,
                             data['viewport-rect'].y + (before.y + 20 - data['stage-offset'].y) / z);
      await page.waitForTimeout(300);
      return new RegExp(':selected-object-ids #\\{#uuid "' + sd + '"\\}').test((await viewport()).text);
    }, {message: 'the diagram selected', timeout: 15000});
  });

  await step('asked about "this", the agent reads and edits it; the board draws the change', async () => {
    let read;
    script = [
      call => {
        const system = [].concat(call.body.system).map(b => b.text ?? b).join('\n');
        if (!system.includes(`${sd} (sequence_diagram)`)) throw new Error(`the selection isn't in the prompt: ${system}`);
        return tool('u1', 'sequence_diagram_read', {sd_id: sd});
      },
      call => {
        read = resultOf(call).ednl.split('\n');
        const server = read[1].match(/:id "([0-9a-f]+)"/)[1];
        return tool('u2', 'sequence_diagram_edit', {sd_id: sd, insert_after: {
          participants: [[server, ['[:participant {:id "c" :type :database} "Cache"]']]],
          messages: [[null, ['[:message {:from "' + server + '" :to "c"} "lookup"]']]]}});
      },
      call => { resultOf(call); return {stop_reason: 'end_turn', content: [{type: 'text', text: 'Added a cache.'}]}; },
    ];
    await page.keyboard.press('Control+.');
    const input = page.locator('[data-wc="ai-chat-input"]');
    await input.waitFor();
    await input.fill('Add a cache to this diagram');
    await input.press('Enter');
    await page.locator('[data-wc="ai-message-agent"]').getByText('Added a cache.').waitFor({timeout: 20000});
    assert.deepEqual(checks, []);
    assert.equal(read.length, 3, 'two participants and a message');
    // Laid out again with a third lifeline: wider, and drawn.
    await waitFor(async () => { const o = await diagram(); return o?.rendered && o.rect.width > before.width + 50; },
      {message: 'the diagram drawn with the new participant', timeout: 20000});
    const now = (await mcp('get_board', {board_id: board, details: true})).objects.find(o => o.id === sd);
    assert.deepEqual(now.participants.map(p => p.name), ['Client', 'Server', 'Cache']);
    assert.deepEqual(now.events.map(e => e.label), ['lookup', 'GET']);
    assert.deepEqual(errors, []);
  });
});
