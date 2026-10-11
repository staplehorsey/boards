// The agent layout evaluation: the same diagram tasks carried out through the
// MCP tools (tests/server/agent-layout/tasks.mjs: an architecture flowchart, a
// decision pipeline, a package mind map, rows of stickies in a section, a
// sequence diagram), each on its own board, opened in the browser (dark mode)
// and scored from what the client drew, without touching anything
// (agent-layout/metrics.mjs): overlaps, label collisions, text overflow,
// connectors through objects, near-miss alignment, objects out of their
// section, titles wider than their section; and how many objects a touch would
// still change (`unsettled`), and how many the server's stored geometry gets
// wrong once it is drawn (`stored≠drawn`, what get_board tells the agent), and
// before any browser has drawn it (`estimate≠drawn`, what add_objects answers).
//
//   BOARDS_URL=http://localhost:8912 node tests/server/agent-layout-eval.mjs [--out DIR] [--variants naive,fix,tools] [--tasks a,b]
//
// Writes DIR/<variant>-<task>.png and DIR/results.json; prints a table.
import {mkdirSync, writeFileSync} from 'node:fs';
import {BASE, api, login, run, waitFor} from './lib.mjs';
import {score, storedMismatch} from './agent-layout/metrics.mjs';
import {fix, naive, tools, TASKS} from './agent-layout/tasks.mjs';

const argv = process.argv.slice(2);
const opt = (name, d) => { const i = argv.indexOf(`--${name}`); return i >= 0 ? argv[i + 1] : d; };
const OUT = opt('out', 'target/agent-layout');
const VARIANTS = opt('variants', 'naive,fix,tools').split(',');
const ONLY = opt('tasks', TASKS.join(',')).split(',');
mkdirSync(OUT, {recursive: true});

async function command(page, title) {
  const menu = page.locator('[data-wc="command-menu"]');
  for (let attempt = 0; attempt < 5 && !(await menu.isVisible()); attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await menu.waitFor({timeout: 3000}).catch(() => {});
  }
  await page.keyboard.type(title);
  await page.getByRole('option', {name: title}).or(menu.getByText(title, {exact: true})).first().waitFor();
  await page.keyboard.press('Enter');
  await menu.waitFor({state: 'detached'});
}

const results = [];
await run('agent layout eval', async browser => {
  const {page} = await login(browser, 'Evaluator');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await command(page, 'Dark color mode').catch(e => console.log('dark mode:', e.message));
  const workspace = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'eval'});
  let id = 0;
  const rpc = async (method, params) => (await (await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: ++id, method, params})})).json()).result;
  const mcp = async (name, args) => {
    const r = await rpc('tools/call', {name, arguments: args});
    if (r.isError) throw new Error(`${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const names = new Set((await rpc('tools/list', {})).tools.map(t => t.name));
  const has = {layout: names.has('layout_objects'), report: names.has('layout_objects')};
  console.log(`server tools: ${names.size}; layout tools: ${has.layout}`);

  for (const variant of VARIANTS) for (const task of ONLY) {
    const board = (await mcp('create_board', {workspace_id: workspace, title: `${variant} ${task}`})).id;
    const started = Date.now();
    await ({naive, fix, tools})[variant][task](mcp, board, has);
    const callMs = Date.now() - started;
    // What the server told the agent before any browser drew the board.
    const estimated = (await mcp('get_board', {board_id: board})).objects;
    await page.goto(`${BASE}/?item=${board}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    // Drawn, and whatever the client writes back written.
    await waitFor(() => page.evaluate(() => {
      const g = window.__boards.geometry();
      return g.length > 0 && g.every(o => o.rendered) && !window.__boards.saving();
    }), {timeout: 20000, message: `${variant} ${task} drawn`});
    await page.keyboard.press('Escape');
    await page.mouse.click(1250, 840);
    await page.keyboard.press('Shift+1');
    await page.waitForTimeout(600);
    await page.screenshot({path: `${OUT}/${variant}-${task}.png`});
    const geometry = await page.evaluate(() => window.__boards.geometry());
    const unsettled = await page.evaluate(() => window.__boards.unsettled());
    const stored = (await mcp('get_board', {board_id: board})).objects;
    const s = score(geometry);
    const mismatch = storedMismatch(stored, geometry);
    const estimate = storedMismatch(estimated, geometry);
    results.push({variant, task, board, callMs, counts: {...s.counts, unsettled: unsettled.length, storedMismatch: mismatch.length, estimateMismatch: estimate.length},
      details: {...s.details, unsettled: unsettled.map(u => `${u.type} "${(u.text || '').slice(0, 24)}"`), storedMismatch: mismatch, estimateMismatch: estimate}});
  }
});

writeFileSync(`${OUT}/results.json`, JSON.stringify(results, null, 2));
const keys = ['overlaps', 'labelCollisions', 'textOverflow', 'edgeThroughNodes', 'misaligned', 'outOfSection', 'titleOverflow', 'unsettled', 'storedMismatch', 'estimateMismatch'];
const pad = (s, n) => String(s).padEnd(n);
console.log('\n' + pad('variant/task', 22) + keys.map(k => pad(k.replace(/([A-Z])/g, ' $1').split(' ').map(w => w.slice(0, 5)).join(''), 11)).join(''));
const total = {};
for (const r of results) {
  console.log(pad(`${r.variant}/${r.task}`, 22) + keys.map(k => pad(r.counts[k], 11)).join(''));
  total[r.variant] ??= Object.fromEntries(keys.map(k => [k, 0]));
  for (const k of keys) total[r.variant][k] += r.counts[k];
}
for (const [v, t] of Object.entries(total)) console.log(pad(`${v}/TOTAL`, 22) + keys.map(k => pad(t[k], 11)).join(''));
