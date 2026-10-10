// The color modes on the surfaces only a server has: in dark, whimsy (light)
// and pure light mode, the board, the inbox, the share menu, every settings tab,
// the AI chat, the comments panel, the time machine and the sign-in page
// follow the mode: <html>'s theme class is the mode's, the surface is dark in
// dark mode and light otherwise (a menu dark in whimsy too), and no text is below 4.5:1 against what is
// painted behind it (save what the original itself draws lower).
//
//   BOARDS_URL=http://localhost:8099 node tests/server/color-modes.mjs
// (SHOTS=<dir> keeps a screenshot of each surface.)
import {mkdirSync} from 'node:fs';
import {auditContrast, backgroundLuminance} from '../../parity/lib/contrast.mjs';
import {assert, BASE, login, openSettings, ready, run, step, closeSettings} from './lib.mjs';

const THEME = {dark: 'us-theme-dark-eddd5437', whimsy: 'us-theme-whimsy-9711fd03', light: 'us-theme-light-84dc03b4'};
// Pure Light is a regular choice here (the original hides it behind a feature flag).
const COMMAND = {dark: 'Dark color mode', whimsy: 'Light color mode', light: 'Pure Light color mode'};
const SHOTS = process.env.SHOTS;
if (SHOTS) mkdirSync(SHOTS, {recursive: true});

// What the original itself draws below 4.5:1 (see parity/port-only/740-color-modes.mjs).
const ORIGINAL_EXCEPTIONS = [
  {bg: '38,175,160'}, // white on the teal primary button
  {bg: '36,132,212'}, {bg: '35,134,222'}, // white on the blue primary button
  {text: /^[A-Z]{1,2}$/}, // an avatar's initials on its color
  {fg: '213,71,91'}, // the red (danger) text of a red-tinted button: 3.2 on a dark panel
  {fg: '177,130,244'}, // the time machine's purple Close (the original's is a purple ×): 4.3
  {fg: '130,145,160'}, // fg-subtler hints in the light modes (the breadcrumb's root, "(Admin)"): 3.2 on white
  {text: /^Start a discussion…$/}, // the discussion prompt under a doc: 3.1
  {fg: '255,255,255', bg: '121,136,151'} // white on the original's select field (common.select, oklch(62% .028 248)): 3.6
];
const excepted = o => ORIGINAL_EXCEPTIONS.some(e => (!e.text || e.text.test(o.text)) && (!e.bg || e.bg === o.bg) && (!e.fg || e.fg === o.fg));

// `elevated`: a menu or bar on the elevated tokens, dark in whimsy too (light
// only in pure light mode), like the original's menus.
async function check(page, mode, where, [x, y], {root, elevated} = {}) {
  await page.waitForTimeout(400);
  if (SHOTS) await page.screenshot({path: `${SHOTS}/${where.replace(/\W+/g, '-')}-${mode}.png`});
  const l = await backgroundLuminance(page, x, y);
  if (mode === 'dark' || (elevated && mode === 'whimsy')) assert.ok(l < 0.35, `${where} is dark in ${mode} mode (luminance ${l.toFixed(2)})`);
  else assert.ok(l > 0.75, `${where} is light in ${mode} mode (luminance ${l.toFixed(2)})`);
  const offenders = (await auditContrast(page, {root, skip: 'code, pre'})).filter(o => !excepted(o));
  assert.deepEqual(offenders, [], `${where} (${mode}): text below 4.5:1: ${JSON.stringify(offenders)}`);
}

// Runs a command menu command: opens the menu (again, while the app is
// still settling and the shortcut does not reach it), types, picks the match.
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

await run('color modes', async browser => {
  const {page, ctx} = await login(browser, 'ColorAlice');
  const boardUrl = page.url();
  for (const mode of ['dark', 'whimsy', 'light']) {
    await step(`${mode}: the command puts the mode on <html>`, async () => {
      await command(page, COMMAND[mode]);
      await page.waitForFunction(cls => document.documentElement.classList.contains(cls), THEME[mode]);
    });
    await step(`${mode}: the board`, async () => {
      await page.keyboard.press('Escape');
      await check(page, mode, 'titlebar', [900, 24]);
    });
    await step(`${mode}: the inbox`, async () => {
      await page.getByRole('link', {name: /Inbox/}).first().click();
      const inbox = page.locator('[data-wc=inbox]');
      await inbox.waitFor();
      const box = await inbox.boundingBox();
      await check(page, mode, 'inbox', [box.x + box.width / 2, box.y + box.height - 20]);
      // (The inbox stays beside the board it opens; going to the board's address closes it.)
      await page.goto(boardUrl);
      await ready(page);
      await page.locator('[data-wc="share-button"]').waitFor();
    });
    await step(`${mode}: the share dialog`, async () => {
      await page.locator('[data-wc="share-button"]').click();
      const dialog = page.locator('[data-wc="share-dialog"]');
      await dialog.waitFor();
      const box = await dialog.boundingBox();
      await check(page, mode, 'share menu', [box.x + 8, box.y + 8], {elevated: true});
      await page.keyboard.press('Escape');
      await page.locator('[data-wc="share-dialog"]').waitFor({state: 'detached'});
    });
    await step(`${mode}: every settings tab`, async () => {
      const dialog = await openSettings(page, 'Workspace settings');
      const tabs = dialog.getByRole('tab');
      const names = await tabs.allInnerTexts();
      assert.ok(names.length > 3, `settings has tabs (${names.join(', ')})`);
      await dialog.getByRole('tab', {name: 'Preferences', exact: true}).click();
      await dialog.getByText('Pure Light', {exact: true}).waitFor();
      for (const name of names) {
        await dialog.getByRole('tab', {name, exact: true}).click();
        await page.waitForTimeout(300);
        const panel = dialog.getByRole('tabpanel');
        const box = await (await panel.count() ? panel.first() : dialog).boundingBox();
        await check(page, mode, `settings ${name}`, [box.x + box.width - 12, box.y + box.height - 12]);
      }
      await closeSettings(page);
    });
    await step(`${mode}: the AI chat`, async () => {
      await page.mouse.click(900, 600);
      await page.keyboard.press('Control+.');
      const panel = page.locator('[data-wc="ai-sidebar"]');
      await panel.waitFor();
      const box = await panel.boundingBox();
      // The panel itself, under its header (its middle is the starter card's text, as in the original).
      await check(page, mode, 'AI chat', [box.x + box.width / 2, box.y + 100]);
      await page.keyboard.press('Control+.');
      await panel.waitFor({state: 'detached'});
    });
    await step(`${mode}: the comments panel`, async () => {
      await command(page, 'Show comments panel');
      const panel = page.locator('[data-wc="comments-panel"]');
      await panel.waitFor();
      const box = await panel.boundingBox();
      await check(page, mode, 'comments panel', [box.x + box.width / 2, box.y + box.height / 2]);
      await panel.getByRole('button', {name: 'Close'}).click();
    });
    await step(`${mode}: the time machine`, async () => {
      await page.locator('[aria-label="Time machine"]').click();
      const timeline = page.locator('[data-wc="history-timeline"]');
      await timeline.waitFor();
      const box = await timeline.boundingBox();
      await check(page, mode, 'time machine', [box.x + 4, box.y + 4]);
      await page.keyboard.press('Escape');
    });
    await step(`${mode}: the sign-in page follows the app's mode`, async () => {
      // The built-in sign-in page; with Zitadel, /auth/login goes to the identity provider's.
      if ((await (await fetch(`${BASE}/app-config`)).json()).auth !== 'builtin') {
        console.log('    (skipped: the server signs in through Zitadel)');
        return;
      }
      const other = await browser.newContext({viewport: {width: 1300, height: 860}});
      await other.addCookies((await ctx.cookies()).filter(c => c.name === 'whicme'));
      const signIn = await other.newPage();
      await signIn.goto(`${BASE}/auth/login`);
      await signIn.locator('main').waitFor();
      await signIn.waitForTimeout(500);
      await check(signIn, mode, 'sign-in page', [10, 10]);
      await other.close();
    });
  }
});
