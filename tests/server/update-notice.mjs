// After the server is upgraded under an open app, the app offers to reload
// (Boards is ready to update, Click to refresh): every answer says the
// server's version (x-boards-version).
//
//   BOARDS_URL=http://localhost:8731 node tests/server/update-notice.mjs
//
// Needs a server with DEV_AUTH=1.
import {BASE, assert, login, openSettings, run, step} from './lib.mjs';

await run('update notice', async browser => {
  await step('the server says its version with each answer', async () => {
    const config = await (await fetch(`${BASE}/app-config`)).json();
    const res = await fetch(`${BASE}/healthz`);
    assert.equal(res.headers.get('x-boards-version'), config.version);
  });

  await step('a newer version on the server shows the update popup; it can be dismissed', async () => {
    const {page} = await login(browser, 'Upd');
    const notice = page.locator('[data-wc=update-notice]');
    assert.equal(await notice.count(), 0, 'the same version: nothing');
    // The server is upgraded: its answers carry another version from now on.
    await page.route('**/api/**', async route => {
      const res = await route.fetch();
      await route.fulfill({response: res, headers: {...res.headers(), 'x-boards-version': '999.0.0'}});
    });
    await openSettings(page, 'Manage people');
    await notice.getByText('Boards is ready to update').waitFor();
    await notice.getByText('Click to refresh').waitFor();
    await notice.getByRole('button', {name: 'Dismiss notice'}).click();
    await notice.waitFor({state: 'detached'});
  });

  await step('a client too old for the server (app.version/compatibility) must reload: no Close', async () => {
    const context = await browser.newContext({viewport: {width: 1300, height: 860}});
    const page = await context.newPage();
    // The server works only with newer clients than this one.
    await page.route('**/app-config', async route => {
      const res = await route.fetch();
      const config = await res.json();
      await route.fulfill({response: res, json: {...config, 'min-client-protocol': 999}});
    });
    await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(`old-${Date.now().toString(36)}@test.dev`)}&name=Old&next=/`);
    const notice = page.locator('[data-wc=update-notice][data-blocking=true]');
    await notice.getByText('Boards was updated on the server — reload to continue').waitFor({timeout: 20000});
    assert.equal(await notice.getByRole('button', {name: 'Dismiss notice'}).count(), 0);
    assert.equal(await page.locator('[data-wc=update-bar]').count(), 0, 'not the old hand-built bar too');
    await context.close();
  });
});
