// An MCP session for trying the tools by hand (or for an agent driving them
// step by step): signs a person in once, keeps their token in a file, and runs
// one tool call per invocation, printing its answer.
//
//   BOARDS_URL=… node tests/server/agent-layout/session.mjs init <state.json>
//   BOARDS_URL=… node tests/server/agent-layout/session.mjs call <state.json> <tool> '<json args>'
//   BOARDS_URL=… node tests/server/agent-layout/session.mjs look <state.json> <board_id> <shot.png>
//       (opens the board in dark mode, waits until drawn, screenshots it and
//       prints the layout score from what the client drew)
import {readFileSync, writeFileSync} from 'node:fs';
import {BASE, api, email, launchBrowser, login, waitFor} from '../lib.mjs';
import {score} from './metrics.mjs';

const [cmd, file, ...rest] = process.argv.slice(2);
const rpc = async (token, method, params) => (await (await fetch(`${BASE}/mcp`, {method: 'POST',
  headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
  body: JSON.stringify({jsonrpc: '2.0', id: 1, method, params})})).json()).result;

if (cmd === 'init') {
  const browser = await launchBrowser();
  const {page, name} = await login(browser, `Agent${Date.now().toString(36)}`);
  const {token} = await api(page, 'account.create-api-token', {name: 'session'});
  const workspace = await page.evaluate(() => window.__boards.workspaceId());
  writeFileSync(file, JSON.stringify({token, workspace, name, email: email(name)}));
  const init = await rpc(token, 'initialize', {});
  console.log(JSON.stringify({workspace, instructions: init.instructions}, null, 1));
  await browser.close();
} else if (cmd === 'call') {
  const {token} = JSON.parse(readFileSync(file, 'utf8'));
  const [tool, args] = rest;
  const r = await rpc(token, 'tools/call', {name: tool, arguments: JSON.parse(args)});
  console.log(r.isError ? `ERROR ${r.content[0].text}` : JSON.stringify(r.structuredContent, null, 1));
} else if (cmd === 'look') {
  const {name, email} = JSON.parse(readFileSync(file, 'utf8'));
  const [board, shot] = rest;
  const browser = await launchBrowser();
  const ctx = await browser.newContext({viewport: {width: 1600, height: 1000}, colorScheme: 'dark'});
  const page = await ctx.newPage();
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(email)}&name=${name}&next=${encodeURIComponent(`/?item=${board}`)}`);
  await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
  await waitFor(() => page.evaluate(() => { const g = window.__boards.geometry(); return g.length && g.every(o => o.rendered) && !window.__boards.saving(); }),
    {timeout: 20000, message: 'drawn'});
  await page.getByText('Skip tour').click({timeout: 2000}).catch(() => {});
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 2000}).catch(() => {});
  await page.mouse.click(1500, 950);
  await page.keyboard.press('Shift+1');
  await page.waitForTimeout(800);
  await page.screenshot({path: shot});
  const g = await page.evaluate(() => window.__boards.geometry());
  const s = score(g);
  console.log(JSON.stringify({counts: {...s.counts, unsettled: (await page.evaluate(() => window.__boards.unsettled())).length}, details: s.details}, null, 1));
  await browser.close();
}
