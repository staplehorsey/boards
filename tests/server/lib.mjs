// Helpers for the server-mode browser tests (tests/server/*.mjs).
//
// The tests drive the app served by a running Boards server with DEV_AUTH=1
// (scripts/dev-server.sh), at BOARDS_URL (default http://localhost:8099).
// Each run uses fresh users, so runs don't see each other's workspaces.
import assert from 'node:assert/strict';
import {launchBrowser} from '../../parity/lib/harness.mjs';

export const BASE = process.env.BOARDS_URL || 'http://localhost:8099';
export const RUN = Date.now().toString(36);
export {assert, launchBrowser};

export const email = name => `${name.toLowerCase()}-${RUN}@test.dev`;

// A browser context logged in as `name` (through /auth/dev-login), with the
// app open at `path`.
export async function login(browser, name, path = '/') {
  const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
  // ACK_DELAY=200: the server's answers to this browser's writes arrive that many ms late (a slow link),
  // so changes from others and the user's own next changes meet writes still in flight.
  const delay = +process.env.ACK_DELAY || 0;
  if (delay) {
    await ctx.routeWebSocket(/.*/, ws => {
      const server = ws.connectToServer();
      ws.onMessage(m => server.send(m));
      server.onMessage(m => (typeof m === 'string' && m.startsWith('{"type":"written"')) ? setTimeout(() => ws.send(m), delay) : ws.send(m));
    });
  }
  const page = await ctx.newPage();
  page.on('pageerror', e => console.log(`[${name}] pageerror:`, e.message));
  page.on('console', m => { if (m.type() === 'error') console.log(`[${name}] console:`, m.text().slice(0, 300)); });
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(email(name))}&name=${encodeURIComponent(name)}&next=${encodeURIComponent(path)}`);
  await ready(page);
  return {ctx, page, name};
}

// Waits until the app has booted and its live sync socket is open.
export async function ready(page) {
  await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
  await page.waitForTimeout(300);
}

// A service call from the page (with its session), answering the JSON body.
export function api(page, action, params = {}) {
  return page.evaluate(async ([action, params]) => {
    const res = await fetch(`/api/${action}`, {method: 'POST', credentials: 'same-origin',
      headers: {'content-type': 'application/json'}, body: JSON.stringify({params})});
    const body = await res.json();
    if (!res.ok) throw new Error(`${action}: ${res.status} ${JSON.stringify(body)}`);
    return body;
  }, [action, params]);
}

export async function waitFor(fn, {timeout = 10000, message = 'condition'} = {}) {
  const start = Date.now();
  for (;;) {
    const value = await fn();
    if (value) return value;
    if (Date.now() - start > timeout) throw new Error(`Timed out waiting for ${message}`);
    await new Promise(r => setTimeout(r, 100));
  }
}

export const tool = (page, name) => page.locator(`[aria-description="${name}"]`).first().click();
// Waits until a text editor has the focus (a placed note ready for typing), instead of a fixed
// pause: typed keys that arrive first would run as shortcuts.
export const editing = page => page.waitForFunction(() => document.activeElement?.isContentEditable, null, {timeout: 15000})
  .catch(async e => {
    const path = `target/server-tests/editing-timeout-${Date.now()}.png`;
    await page.screenshot({path}).catch(() => {});
    const active = await page.evaluate(() => document.activeElement?.outerHTML?.slice(0, 200)).catch(() => '?');
    throw new Error(`no text editor took the focus (screenshot ${path}; focus on ${active}): ${e.message}`);
  });

export const objects = page => page.evaluate(() => window.__boards.objects());

// Runs named test steps, reporting each; exits non-zero on the first failure.
export async function run(name, steps) {
  const browser = await launchBrowser();
  const started = Date.now();
  try {
    await steps(browser);
    console.log(`ok ${name} (${((Date.now() - started) / 1000).toFixed(1)}s)`);
  } catch (e) {
    console.error(`FAILED ${name}:`, e);
    process.exitCode = 1;
  } finally {
    await browser.close();
  }
}

export async function step(label, fn) {
  const started = Date.now();
  await fn();
  console.log(`  ✓ ${label} (${Date.now() - started}ms)`);
}

// Opens the settings dialog with a command menu command (e.g. "Workspace
// settings"), trying again while the app is still settling; answers the dialog.
export async function openSettings(page, command = 'Workspace settings') {
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
  for (let attempt = 0; attempt < 5 && !(await dialog.isVisible()); attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.keyboard.type(command);
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await dialog.waitFor({timeout: 5000}).catch(() => {});
  }
  await dialog.waitFor();
  return dialog;
}

// Picks an option of the original's select (common.select: a field with
// role listbox, opening a menu of role option buttons), as Playwright's
// selectOption does for a native one: `option` is the option's value, or
// {label}, or {index}. `field` is the field (e.g. getByLabel('Role')).
export async function choose(field, option) {
  const page = field.page();
  await field.click();
  const options = page.locator('[role=option]');
  await options.first().waitFor();
  if (option && typeof option === 'object' && 'index' in option) await options.nth(option.index).click();
  else if (option && typeof option === 'object' && 'label' in option) await options.filter({hasText: option.label}).first().click();
  else await page.locator(`[role=option][data-value="${String(option).replace(/"/g, '\\"')}"]`).first().click();
  await options.first().waitFor({state: 'detached'});
}

// The value of the original's select (its field's data-value), as inputValue() reads a native one's.
export const chosen = field => field.getAttribute('data-value');

// The labels of the original's select's options, in order (its menu opens and closes again).
export async function optionLabels(field) {
  const page = field.page();
  await field.click();
  const options = page.locator('[role=option]');
  await options.first().waitFor();
  const labels = await options.allInnerTexts();
  await page.keyboard.press('Escape');
  await options.first().waitFor({state: 'detached'});
  return labels;
}

// Leaves the settings page by its back link, as the original's settings (a page, not a dialog) take no Escape.
export async function closeSettings(page) {
  const settings = page.getByRole('dialog', {name: 'Workspace settings'});
  await settings.getByRole('button', {name: 'Back to workspace'}).click();
  await settings.waitFor({state: 'detached'});
}
