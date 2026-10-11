// A small harness for trying MCP calls against a running server and seeing
// what the client draws of them: logs in, makes a token and a board, runs
// `fn(mcp, board)`, opens the board, and answers its geometry (and a
// screenshot when SHOT is set).
//
//   BOARDS_URL=… node tests/server/agent-layout/probe.mjs <script.mjs>
// where script.mjs exports default async (mcp, board) => {…}.
import path from 'node:path';
import {BASE, api, login, run, waitFor} from '../lib.mjs';

const script = (await import(path.resolve(process.argv[2]))).default;
await run('probe', async browser => {
  const {page} = await login(browser, 'Probe');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const workspace = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'probe'});
  let id = 0;
  const mcp = async (name, args) => {
    const r = (await (await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++id, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
    if (r.isError) throw new Error(`${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const board = (await mcp('create_board', {workspace_id: workspace, title: 'Probe'})).id;
  const out = await script(mcp, board);
  await page.goto(`${BASE}/?item=${board}`);
  await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
  await waitFor(() => page.evaluate(() => { const g = window.__boards.geometry(); return g.length && g.every(o => o.rendered) && !window.__boards.saving(); }),
    {timeout: 20000, message: 'drawn'});
  await page.keyboard.press('Shift+1');
  await page.waitForTimeout(500);
  if (process.env.SHOT) await page.screenshot({path: process.env.SHOT});
  console.log(JSON.stringify({out, geometry: await page.evaluate(() => window.__boards.geometry())}, null, 1));
});
