// Characterization of co-editing one paragraph of a doc: what two or three people typing in the same
// block at once end up with (docs/EDITOR-MODEL.md). Each case reports on its own, so a run lists what
// holds and what is lost.
//
//   BOARDS_URL=http://localhost:8631 node tests/server/doc-concurrent.mjs
import {BASE, api, assert, launchBrowser, login, ready, waitFor} from './lib.mjs';

const results = [];
const check = async (label, fn) => {
  try { await fn(); results.push([label, true]); console.log(`  ok   ${label}`); }
  catch (e) { results.push([label, false]); console.log(`  FAIL ${label}: ${String(e.message).split('\n')[0].slice(0, 300)}`); }
};

const paragraph = page => page.locator('[data-wc=page-viewport] [data-block-id]').nth(1);
const text = async page => (await paragraph(page).innerText()).replace(/[⁠​]/g, '');
const settle = ms => new Promise(r => setTimeout(r, ms));

// A fresh doc with the one paragraph `first`, open for Alice and Bob (who has its link).
async function newDoc(alice, bob, first) {
  const a = alice.page;
  await a.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
  await a.waitForTimeout(500);
  await a.locator('[aria-label="Create new..."]').first().click({force: true});
  await a.waitForTimeout(500);
  await a.getByText('Doc', {exact: true}).first().click();
  await a.waitForTimeout(1500);
  await a.keyboard.type('Concurrent');
  await a.keyboard.press('Enter');
  await a.keyboard.type(first);
  await settle(1500);
  await bob.page.goto(a.url());
  await ready(bob.page);
  await waitFor(async () => (await text(bob.page)) === first, {message: 'Bob sees the paragraph'});
}

// The caret at offset `n` of the paragraph, the editor focused.
async function caretAt(page, n) {
  await paragraph(page).click();
  await page.keyboard.press('Home');
  for (let i = 0; i < n; i++) await page.keyboard.press('ArrowRight');
}

// What a fresh load of the doc says (what the server holds).
async function stored(browser, url, name) {
  const who = await login(browser, name, new URL(url).pathname);
  try { await waitFor(async () => (await paragraph(who.page).count()) > 0, {message: 'stored paragraph'}); return await text(who.page); }
  finally { await who.ctx.close(); }
}

const browser = await launchBrowser();
try {
  const alice = await login(browser, 'CcAlice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'ccbob@test.dev'});
  const bob = await login(browser, 'CcBob', new URL(inviteUrl).pathname);

  console.log('co-editing one paragraph');

  await check('typing at different spots: every character survives, both agree', async () => {
    await newDoc(alice, bob, 'Hello world');
    await caretAt(alice.page, 0);
    await caretAt(bob.page, 11);
    await Promise.all([alice.page.keyboard.type('AAAA', {delay: 40}), bob.page.keyboard.type('BBBB', {delay: 40})]);
    await settle(2500);
    const [ta, tb] = [await text(alice.page), await text(bob.page)];
    assert.equal(ta, 'AAAAHello worldBBBB', `Alice has ${JSON.stringify(ta)}`);
    assert.equal(tb, ta, `Bob has ${JSON.stringify(tb)}`);
    assert.equal(await stored(browser, alice.page.url(), 'CcCarol1'), ta, 'the server holds the same text');
  });

  await check('typing at the same spot: every character survives, in an order both agree on', async () => {
    await newDoc(alice, bob, 'Same');
    await caretAt(alice.page, 4);
    await caretAt(bob.page, 4);
    await Promise.all([alice.page.keyboard.type('1111', {delay: 40}), bob.page.keyboard.type('2222', {delay: 40})]);
    await settle(2500);
    const [ta, tb] = [await text(alice.page), await text(bob.page)];
    assert.ok(ta.startsWith('Same') && [...ta.slice(4)].sort().join('') === '11112222', `Alice has ${JSON.stringify(ta)}`);
    assert.equal(tb, ta, `Bob has ${JSON.stringify(tb)}`);
    assert.equal(await stored(browser, alice.page.url(), 'CcCarol2'), ta, 'the server holds the same text');
  });

  await check('remote typing before my caret leaves it on the same character', async () => {
    await newDoc(alice, bob, 'Hello world');
    await caretAt(bob.page, 5); // after "Hello"
    await caretAt(alice.page, 0);
    await alice.page.keyboard.type('>>> ', {delay: 40});
    await waitFor(async () => (await text(bob.page)).startsWith('>>> Hello'), {message: 'Bob has the remote text'});
    await settle(500);
    await bob.page.keyboard.type('X');
    await settle(1500);
    assert.equal(await text(bob.page), '>>> HelloX world', 'Bob typed where his caret was');
  });

  await check('a bold mark survives typing inside it and around it', async () => {
    await newDoc(alice, bob, 'one two three');
    await caretAt(alice.page, 4);
    for (let i = 0; i < 3; i++) await alice.page.keyboard.press('Shift+ArrowRight');
    await alice.page.keyboard.press('Control+b'); // "two" bold
    await settle(1500);
    await caretAt(bob.page, 6); // inside "two"
    await caretAt(alice.page, 13);
    await Promise.all([bob.page.keyboard.type('__', {delay: 40}), alice.page.keyboard.type('!!', {delay: 40})]);
    await settle(2500);
    for (const who of [alice, bob]) {
      assert.equal(await text(who.page), 'one tw__o three!!', `${who.name} has ${JSON.stringify(await text(who.page))}`);
      const bold = await paragraph(who.page).evaluate(el => [...el.querySelectorAll('strong,b,[style*="bold"],[class*="bold"]')].map(e => e.textContent).join('|'));
      assert.ok(/tw/.test(bold) && /o\b|o$/.test(bold) || bold.includes('two') || bold.includes('tw__o'), `${who.name}: the bold text is ${JSON.stringify(bold)}`);
    }
  });

  await check('a comment anchor stays on its text when someone types before it', async () => {
    await newDoc(alice, bob, 'anchor text here');
    await caretAt(alice.page, 7);
    for (let i = 0; i < 4; i++) await alice.page.keyboard.press('Shift+ArrowRight');
    await alice.page.keyboard.press('Control+Alt+m').catch(() => {});
    const before = await paragraph(alice.page).evaluate(el => el.querySelectorAll('[data-comment-tag]').length);
    assert.ok(before > 0, 'no comment anchor could be made with the shortcut (setup)');
    await caretAt(bob.page, 0);
    await bob.page.keyboard.type('>>', {delay: 40});
    await settle(2000);
    const anchored = await paragraph(alice.page).evaluate(el => [...el.querySelectorAll('[data-comment-tag]')].map(e => e.textContent).join(''));
    assert.equal(anchored, 'text', `the anchored text is ${JSON.stringify(anchored)}`);
  });

  await check('another person\'s caret stays on its character when I type before it', async () => {
    await newDoc(alice, bob, 'Hello world');
    await caretAt(alice.page, 5);
    await settle(800);
    const spot = page => page.evaluate(() => {
      const caret = document.querySelector('[data-wc=doc-presence] [data-user], [data-wc=doc-presence] > *');
      const el = document.querySelector('[data-wc=page-viewport] [data-block-id]:nth-of-type(2)') || document.querySelectorAll('[data-wc=page-viewport] [data-block-id]')[1];
      if (!caret || !el) return null;
      const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
      const r = caret.getBoundingClientRect();
      const base = el.getBoundingClientRect();
      return {x: r.left, y: r.top, width: r.width, left: base.left};
    });
    const first = await spot(bob.page);
    assert.ok(first, 'Bob sees Alice\'s caret');
    await caretAt(bob.page, 0);
    await bob.page.keyboard.type('>>>>', {delay: 40});
    await settle(2000);
    const second = await spot(bob.page);
    assert.ok(second, 'Bob still sees Alice\'s caret');
    const moved = second.x - first.x;
    assert.ok(moved > 10, `Alice's caret moved ${moved}px right with the 4 characters typed before it`);
  });

  await check('undo takes back only my own typing', async () => {
    await newDoc(alice, bob, 'Base');
    await caretAt(alice.page, 4);
    await alice.page.keyboard.type('AAA', {delay: 40});
    await settle(1500);
    await caretAt(bob.page, 0);
    await bob.page.keyboard.type('BBB', {delay: 40});
    await settle(2000);
    await alice.page.keyboard.press('Control+z');
    await settle(2000);
    const [ta, tb] = [await text(alice.page), await text(bob.page)];
    assert.equal(ta, 'BBBBase', `Alice has ${JSON.stringify(ta)}`);
    assert.equal(tb, ta, `Bob has ${JSON.stringify(tb)}`);
  });
} finally {
  await browser.close();
}
const failed = results.filter(([, ok]) => !ok).length;
console.log(`${failed ? 'FAILED' : 'ok'} co-editing: ${results.length - failed} of ${results.length} hold`);
if (failed) process.exitCode = 1;
