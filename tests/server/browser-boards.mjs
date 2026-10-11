// Boards of your own before you have an account (local.browser-boards): someone who opens a
// share link makes boards kept in their browser, goes back to what was shared with them, then
// logs in and brings the boards into their account.
//
//   BOARDS_URL=http://localhost:8911 node tests/server/browser-boards.mjs
import {BASE, RUN, api, assert, email, login, run, step, waitFor} from './lib.mjs';

const FOLDER = '33333333-3333-4333-8333-333333333333'; // local.library/folder-id
// SHOTS=dir: screenshots of the cards and the dialog.
const shot = async (page, name) => process.env.SHOTS && page.screenshot({path: `${process.env.SHOTS}/${name}.png`});

await run('boards in this browser', async browser => {
  const {page: a} = await login(browser, 'BrowserAnn');
  const shared = await a.evaluate(() => window.__boards.selectedId());
  await api(a, 'items.set-public-access', {'item-id': shared, access: 'view'});
  const url = new URL(await a.evaluate(() => window.__boards.selectedUrl()), BASE);
  const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
  const v = await ctx.newPage();
  v.on('pageerror', e => console.log('[visitor] page error:', e.message));
  const libraryBoards = () => v.evaluate(f => window.__boardsLocalSync?.children(f).filter(c => c.type === 'file') ?? null, FOLDER);

  await step('a visitor of a share link is offered boards of their own', async () => {
    await v.goto(url.href);
    await v.locator('[data-wc="browser-boards-card"]').waitFor({timeout: 30000});
    assert.equal(await v.locator('[data-wc="browser-open"]').count(), 0, 'none made yet');
    await shot(v, '1-guest-card');
  });

  await step('New board opens the browser library with a new board in it', async () => {
    await v.locator('[data-wc="browser-new-board"]').click();
    await v.locator('[data-wc="browser-library-card"]').waitFor({timeout: 30000});
    await waitFor(async () => (await libraryBoards())?.length === 1, {message: 'a board in the library'})
      .catch(async e => { await v.screenshot({path: 'target/browser-boards-new.png'}); console.log('library:', JSON.stringify(await libraryBoards()), v.url()); throw e; });
    assert.ok(!(new URL(v.url())).searchParams.has('browser'), 'the URL is clean');
    await shot(v, '2-library');
  });

  await step('it is kept: a reload of the app\'s address opens the library again', async () => {
    await v.evaluate(() => new Promise(r => setTimeout(r, 1500))); // the library saves after a quiet moment
    await v.goto(`${BASE}/`);
    await v.locator('[data-wc="browser-library-card"]').waitFor({timeout: 30000});
    await waitFor(async () => (await libraryBoards())?.length === 1, {message: 'the board after a reload'});
  });

  await step('the library links back to what was shared, which counts the boards kept here', async () => {
    await v.locator('[data-wc="browser-shared-link"]').first().click();
    await v.locator('[data-wc="browser-boards-card"]').waitFor({timeout: 30000});
    await v.locator('[data-wc="browser-open"]', {hasText: 'Your boards (1)'}).waitFor();
  });

  await step('logging in offers to bring the boards along, and they land in My boards', async () => {
    const who = email(`BrowserBen${RUN}`);
    await v.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who)}&name=BrowserBen&next=${encodeURIComponent('/?bring=1')}`);
    const dialog = v.locator('[data-wc="bring-browser-boards"]');
    await dialog.waitFor({timeout: 30000}).catch(async e => {
      await v.screenshot({path: 'target/browser-boards-login.png'});
      console.log('after login:', v.url(), await v.evaluate(() => JSON.stringify({server: !!window.__boards, local: !!window.__boardsLocalSync, user: window.__boards ? null : null})));
      throw e;
    });
    assert.match(await dialog.innerText(), /a board in this browser/);
    await shot(v, '3-bring');
    await v.locator('[data-wc="bring-browser-boards-add"]').click();
    await dialog.getByText('They\'re here').waitFor({timeout: 30000})
      .catch(async e => { console.log('dialog:', await dialog.innerText()); throw e; });
    await dialog.getByRole('button', {name: 'Done'}).click();
    const me = await api(v, 'account.get-user');
    const own = me.workspaces.find(w => !w.guest) ?? me.workspaces[0];
    // (The workspace's My boards: the import's place, as Import… in the app.)
    const sections = Object.entries(own).filter(([k, v]) => k.endsWith('section-id') && v).map(([, v]) => v);
    assert.ok(sections.length, JSON.stringify(own));
    await waitFor(async () => {
      for (const section of sections)
        if ((await api(v, 'items.list', {'parent-id': section})).some(i => i['item-type'] === 'file')) return true;
      return false;
    }, {message: 'the board in My boards', timeout: 20000});
  });

  await step('the browser\'s copy is emptied, so nothing is offered twice', async () => {
    await v.goto(`${BASE}/?bring=1`);
    await v.waitForFunction(() => window.__boards?.connected?.(), null, {timeout: 30000});
    await v.waitForTimeout(1500);
    assert.equal(await v.locator('[data-wc="bring-browser-boards"]').count(), 0);
  });
  await ctx.close();
});
