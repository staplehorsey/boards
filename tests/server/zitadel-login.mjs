// Logging in through Zitadel (no dev login): opening the app while logged
// out goes to the identity provider, and the app opens after signing in.
// Needs the development stack's Zitadel (deploy/dev.env) and a server whose
// PUBLIC_URL is BOARDS_URL.
//
//   node tests/server/zitadel-login.mjs
import {BASE, assert, ready, run, step} from './lib.mjs';

const USER = process.env.ZITADEL_USER || 'admin@boards.test';
const PASSWORD = process.env.ZITADEL_PASSWORD || 'Admin-pass-123!';

await run('zitadel login', async browser => {
  const ctx = await browser.newContext();
  const page = await ctx.newPage();

  await step('opening the app while logged out goes to the login page', async () => {
    await page.goto(`${BASE}/`);
    await page.waitForURL(url => url.port === '8081' || url.pathname.startsWith('/ui/'), {timeout: 20000});
  });

  await step('signing in opens the app', async () => {
    const loginName = page.locator('input[name="loginName"], #loginName');
    await loginName.fill(USER);
    await page.locator('button[type="submit"], #submit-button').first().click();
    await page.locator('input[type="password"]').fill(PASSWORD);
    await page.locator('button[type="submit"], #submit-button').first().click();
    // Zitadel may offer setting up 2FA: skip it.
    for (let i = 0; i < 5 && !page.url().startsWith(BASE); i++) {
      const skip = page.getByRole('button', {name: /skip/i});
      if (await skip.isVisible().catch(() => false)) await skip.click();
      await page.waitForTimeout(1000);
    }
    await page.waitForURL(url => url.href.startsWith(BASE), {timeout: 20000});
    await ready(page);
    const name = await page.getByRole('button', {name: 'Workspace menu'}).textContent();
    assert.ok(name.length > 0);
    console.log('    workspace:', name);
  });
});
