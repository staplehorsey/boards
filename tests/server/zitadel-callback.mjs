// Zitadel mode still signs people in: /auth/login → Zitadel's login page →
// /auth/callback → a session.
//
//   BOARDS_URL=http://localhost:8712 ZITADEL_USER=admin@boards.test \
//   ZITADEL_PASSWORD='Admin-pass-123!' node tests/server/zitadel-callback.mjs
import assert from 'node:assert/strict';
import {launchBrowser} from '../../parity/lib/harness.mjs';

const base = process.env.BOARDS_URL || 'http://localhost:8080';
const browser = await launchBrowser();
try {
  const page = await (await browser.newContext()).newPage();
  const config = await (await fetch(base + '/app-config')).json();
  assert.equal(config.auth, 'zitadel');
  await page.goto(base + config['login-url'] + '?next=/healthz');
  await page.fill('#loginName', process.env.ZITADEL_USER);
  await page.click('#submit-button');
  await page.fill('#password', process.env.ZITADEL_PASSWORD);
  await page.click('#submit-button');
  for (let i = 0; i < 5 && !page.url().startsWith(base); i++) {
    const skip = await page.$('#skip-button, button[name="skip"]');
    if (skip) await skip.click();
    await page.waitForTimeout(1000);
  }
  await page.waitForURL(u => u.toString().startsWith(base), {timeout: 15000});
  const me = await page.evaluate(async () => (await fetch('/api/account.get-user', {method: 'POST'})).json());
  assert.equal(me.email, process.env.ZITADEL_USER.toLowerCase());
  assert.equal(me.auth, 'zitadel');
  console.log('✓ zitadel login as', me.email, '— workspaces:', me.workspaces.map(w => w.name).join(', '));
} finally {
  await browser.close();
}
