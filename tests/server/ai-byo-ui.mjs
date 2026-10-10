// Bring your own AI in the app: without any AI key the agent panel shows how
// to add one; Settings → My AI takes a provider, its address, the key and a
// model from the provider's list, tests the connection and saves (the key
// shown afterwards only by its last 4); the agent then answers on it.
// Settings → AI is the workspace's key, with whether members may use their
// own. The key is never in the app's state: a bug report's snapshot doesn't
// have it.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8853 node tests/server/ai-byo-ui.mjs
//   (a server with AI_KEYS_SECRET and without ANTHROPIC_API_KEY)
import http from 'node:http';
import {gunzipSync} from 'node:zlib';
import {api, assert, login, openSettings, run, step, waitFor, choose, closeSettings} from './lib.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT'); process.exit(0); }
const KEY = 'sk-ui-own-key-Pw84Ls02Vn67Kt3d';
const calls = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    calls.push({url: req.url, auth: req.headers.authorization, body: body ? JSON.parse(body) : null});
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(req.url.endsWith('/models')
      ? {object: 'list', data: [{id: 'llama-ui', object: 'model'}, {id: 'other-ui', object: 'model'}]}
      : {choices: [{index: 0, finish_reason: 'stop', message: {role: 'assistant', content: 'Hello from my own model.'}}],
         usage: {prompt_tokens: 10, completion_tokens: 5}}));
  });
}).listen(stubPort);

await run('bring your own AI UI', async browser => {
  const {page} = await login(browser, 'ByoUiAnn');
  const me = await api(page, 'account.get-user');
  if (me['ai-server-key?']) { console.log('skipped: needs a server without ANTHROPIC_API_KEY'); stub.close(); return; }
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});

  await step('with no key anywhere, the agent panel shows how to add one', async () => {
    await page.keyboard.press('Control+.');
    const add = page.locator('[data-wc="ai-add-key"]');
    await add.getByText('Add an AI key to use the agent').waitFor();
    await add.getByRole('button', {name: 'Add an AI key'}).waitFor();
    await add.getByRole('button', {name: 'Add your own key'}).click();
    await dialog.locator('[data-wc="ai-settings-personal"]').waitFor();
  });

  await step('My AI: provider, address, key, a model from the list; test, then save', async () => {
    const form = dialog.locator('[data-wc="ai-key-form-personal"]');
    await choose(form.getByLabel('Provider'), 'openai-compatible');
    await form.getByLabel('Server address').fill(`http://127.0.0.1:${stubPort}/v1`);
    await form.getByLabel('API key').fill(KEY);
    await form.getByRole('button', {name: 'Load models'}).click();
    await choose(form.getByLabel('Model', {exact: true}), 'llama-ui');
    await form.getByRole('button', {name: 'Test connection'}).click();
    await form.locator('[data-wc="ai-key-status"]').getByText('Connected: llama-ui answered.').waitFor();
    await form.getByRole('button', {name: 'Save'}).click();
    const saved = dialog.locator('[data-wc="ai-saved-key"]');
    await saved.waitFor();
    assert.match(await saved.innerText(), new RegExp(`llama-ui.*key ••••${KEY.slice(-4)}`));
    assert.equal(await dialog.locator('[data-wc="ai-key-form-personal"]').getByLabel('API key').inputValue(), '', 'the key leaves the form');
    await dialog.locator('[data-wc="ai-using"]').getByText('your own key').waitFor();
    assert.ok(!JSON.stringify(await api(page, 'ai.get-settings', {'workspace-id': await page.evaluate(() => window.__boards.workspaceId())})).includes(KEY));
  });

  await step('the agent answers on the key', async () => {
    await closeSettings(page);
    const input = page.locator('[data-wc="ai-chat-input"]');
    await input.waitFor();
    await input.fill('Hi there');
    await input.press('Enter');
    await page.locator('[data-wc="ai-message-agent"]').getByText('Hello from my own model.').waitFor();
    assert.equal(calls.at(-1).auth, `Bearer ${KEY}`);
    assert.equal(calls.at(-1).body.model, 'llama-ui');
  });

  await step('Settings → AI: the workspace\'s key, and whether members may use their own', async () => {
    await openSettings(page);
    await dialog.getByRole('tab', {name: 'AI', exact: true}).click();
    const tab = dialog.locator('[data-wc="ai-settings-workspace"]');
    await tab.getByText('Workspace AI key').waitFor();
    const allow = tab.locator('[data-wc="ai-allow-personal"]');
    assert.equal(await allow.isChecked(), true);
    await allow.click();
    // It changes at once, before the server answers.
    await waitFor(async () => (await allow.getAttribute('aria-checked')) === 'false', {message: 'off at once'});
    const w = await page.evaluate(() => window.__boards.workspaceId());
    await waitFor(async () => (await api(page, 'ai.get-settings', {'workspace-id': w}))['allow-personal?'] === false, {message: 'saved'});
    await allow.click();
    await waitFor(async () => (await allow.getAttribute('aria-checked')) === 'true', {message: 'on at once'});
    await waitFor(async () => (await api(page, 'ai.get-settings', {'workspace-id': w}))['allow-personal?'] === true, {message: 'back on'});
    // Twice in a row, without waiting for the server: it ends where the clicks left it.
    await allow.click();
    await allow.click();
    await waitFor(async () => (await allow.getAttribute('aria-checked')) === 'true' &&
      (await api(page, 'ai.get-settings', {'workspace-id': w}))['allow-personal?'] === true, {message: 'on after two clicks'});
    await closeSettings(page);
  });

  await step('a bug report\'s snapshot of the app has no key in it', async () => {
    // The snapshot the report uploads (a gzipped Blob sent by XHR), kept as it is sent.
    await page.evaluate(() => {
      const send = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.send = function (body) {
        if (body instanceof Blob) body.arrayBuffer().then(b => { window.__snapshot = Array.from(new Uint8Array(b)); });
        return send.call(this, body);
      };
    });
    await page.getByRole('button', {name: 'Help & feedback'}).click();
    await page.getByRole('menuitem', {name: 'Report an issue'}).click();
    const report = page.getByRole('dialog', {name: 'Report an issue'});
    await report.getByPlaceholder('Please describe the issue...').fill('Checking the snapshot');
    await report.getByRole('button', {name: 'Submit'}).click();
    await report.getByText('✔ Thanks!').waitFor();
    const bytes = await waitFor(() => page.evaluate(() => window.__snapshot), {message: 'the snapshot upload'});
    const edn = gunzipSync(Buffer.from(bytes)).toString('utf8');
    assert.match(edn, /Checking the snapshot/);
    assert.ok(!edn.includes(KEY) && !edn.includes(KEY.slice(0, 14)), 'no key in the snapshot');
  });
  stub.close();
});
