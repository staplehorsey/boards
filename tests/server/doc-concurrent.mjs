// Characterization of co-editing one paragraph of a doc: what two or three people typing in the same
// block at once end up with (docs/EDITOR-MODEL.md). Each case reports on its own, so a run lists what
// holds and what is lost.
//
//   BOARDS_URL=http://localhost:8631 node tests/server/doc-concurrent.mjs
import {BASE, api, assert, launchBrowser, login, ready, waitFor} from './lib.mjs';

const results = [];
// The two pages of the case in hand: after it, both must say what the server holds.
let pair = null;
const converged = async () => {
  if (!pair) return;
  const [alice, bob] = pair;
  await settle(2000);
  const [ta, tb, ts] = [await text(alice.page), await text(bob.page), await stored(bob)];
  assert.ok(ta === ts && tb === ts, `the pages diverged: Alice ${JSON.stringify(ta)}, Bob ${JSON.stringify(tb)}, server ${JSON.stringify(ts)}`);
};
const check = async (label, fn) => {
  if (process.env.ONLY && !label.includes(process.env.ONLY)) return;
  for (let i = 0; i < +(process.env.REPEAT || 1); i++) try { pair = null; await fn(); await converged(); results.push([label, true]); console.log(`  ok   ${label}`); }
  catch (e) { results.push([label, false]); console.log(`  FAIL ${label}: ${String(e.message).split('\n')[0].slice(0, 300)}`); }
};

const paragraph = page => page.locator('[data-wc=page-viewport] [data-block-id]').nth(1);
const text = async page => (await paragraph(page).innerText({timeout: 3000}).catch(() => '')).replace(/[⁠​]/g, '');
let docId;
let docs = 0;
let lastTitle;
const settle = ms => new Promise(r => setTimeout(r, ms));

// The offset of the focus of the page's selection in the paragraph, and the text bold in it.
const ownCaret = page => page.evaluate(() => {
  const el = document.querySelectorAll('[data-wc=page-viewport] [data-block-id]')[1], sel = getSelection();
  if (!el || !sel.focusNode || !el.contains(sel.focusNode)) return null;
  const r = document.createRange(); r.setStart(el, 0); r.setEnd(sel.focusNode, sel.focusOffset);
  return r.toString().replace(/[\u2060\u200b]/g, '').length;
});
const boldText = page => paragraph(page).evaluate(el => {
  const w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT); let out = '', n;
  while ((n = w.nextNode())) if (+getComputedStyle(n.parentElement).fontWeight >= 600) out += n.data;
  return out.replace(/[\u2060\u200b]/g, '');
});
// The offset another person's caret is drawn at in this page: the one whose position is nearest to it.
const othersCaret = page => page.evaluate(() => {
  const caret = document.querySelector('[data-wc=doc-presence] [data-wc=doc-caret]');
  const el = document.querySelectorAll('[data-wc=page-viewport] [data-block-id]')[1];
  if (!caret || !el) return null;
  const x = caret.getBoundingClientRect().left;
  const nodes = []; const w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT); let n;
  while ((n = w.nextNode())) nodes.push(n);
  let best = null, at = 0;
  for (const t of nodes) for (let i = 0; i <= t.length; i++) {
    const r = document.createRange(); r.setStart(t, i); r.setEnd(t, i);
    const left = r.getBoundingClientRect().left;
    const d = Math.abs(left - x);
    if (best === null || d < best) best = d, at = nodes.slice(0, nodes.indexOf(t)).reduce((a, m) => a + m.length, 0) + i;
  }
  return at;
});
const all = async (alice, bob) => `Alice ${JSON.stringify(await text(alice.page))}, Bob ${JSON.stringify(await text(bob.page))}, server ${JSON.stringify(await stored(bob).catch(e => '(unreadable: ' + e.message.split('\n')[0] + ')'))}`;

// A fresh doc with the one paragraph `first`, open for Alice and Bob (who has its link).
async function newDoc(alice, bob, first) {
  pair = [alice, bob];
  const a = alice.page;
  await a.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
  await a.waitForTimeout(500);
  await a.locator('[aria-label="Create new..."]').first().click({force: true});
  await a.waitForTimeout(500);
  await a.getByText('Doc', {exact: true}).first().click();
  await a.waitForTimeout(1500);
  const title = lastTitle = `Concurrent ${++docs}`;
  await a.keyboard.type(title);
  await a.keyboard.press('Enter');
  await a.keyboard.type(first);
  await settle(1500);
  docId = await a.evaluate(() => window.__boards.selectedId());
  await bob.page.getByText(title, {exact: true}).first().click({timeout: 20000});
  await waitFor(async () => (await text(bob.page)) === first, {message: 'Bob sees the paragraph'});
}

// The caret at offset `n` of the paragraph, the editor focused.
async function caretAt(page, n) {
  await paragraph(page).click();
  if (n === 'end') { await page.keyboard.press('End'); return; }
  await page.keyboard.press('Home');
  for (let i = 0; i < n; i++) await page.keyboard.press('ArrowRight');
}

// What a fresh load of the doc says (what the server holds), as Bob sees it on a new page.
async function stored(bob) {
  const page = await bob.ctx.newPage();
  try {
    await page.goto(BASE);
    await ready(page);
    await page.getByText(lastTitle, {exact: true}).first().click({timeout: 20000});
    await waitFor(async () => (await paragraph(page).count()) > 0, {message: 'stored paragraph'});
    await page.waitForTimeout(500);
    return await text(page);
  } finally { await page.close(); }
}

const browser = await launchBrowser();
try {
  const alice = await login(browser, 'CcAlice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'ccbob@test.dev'});
  const bob = await login(browser, 'CcBob', new URL(inviteUrl).pathname);

  // ACK_DELAY=200: the server's answers to writes reach both pages that many ms late (a slow link), so
  // changes from the other side arrive while an own write is still in flight.
  const delay = +process.env.ACK_DELAY || 0;
  if (delay) for (const u of [alice, bob]) {
    await u.ctx.routeWebSocket(/.*/, ws => {
      const server = ws.connectToServer();
      const log = (dir, m) => { if (process.env.LOGWS && typeof m === 'string' && /"type":"(write|written|updated|items)"/.test(m)) console.log(`    ${u.name} ${dir} ${m.slice(0, 700)}`); };
      ws.onMessage(m => { log('->', m); server.send(m); });
      server.onMessage(m => { log('<-', m); return (typeof m === 'string' && m.startsWith('{"type":"written"')) ? setTimeout(() => ws.send(m), delay) : ws.send(m); });
    });
    await u.page.reload();
    await ready(u.page);
  }

  console.log('co-editing one paragraph');

  await check('typing at different spots: every character survives, both agree', async () => {
    await newDoc(alice, bob, 'Hello world');
    await caretAt(alice.page, 0);
    await caretAt(bob.page, 'end');
    globalThis.__seen = [await ownCaret(alice.page), await ownCaret(bob.page)];
    await Promise.all([alice.page.keyboard.type('AAAA', {delay: 40}), bob.page.keyboard.type('BBBB', {delay: 40})]);
    await settle(2500);
    const [ta, tb] = [await text(alice.page), await text(bob.page)];
    assert.ok(ta === 'AAAAHello worldBBBB' && tb === ta, `expected "AAAAHello worldBBBB" (carets at the start of typing: ${globalThis.__seen}): ${await all(alice, bob)}`);
    assert.equal(await stored(bob), ta, 'the server holds the same text');
  });

  await check('typing at the same spot: every character survives, in an order both agree on', async () => {
    await newDoc(alice, bob, 'Same');
    await caretAt(alice.page, 4);
    await caretAt(bob.page, 4);
    await Promise.all([alice.page.keyboard.type('1111', {delay: 40}), bob.page.keyboard.type('2222', {delay: 40})]);
    await settle(2500);
    const [ta, tb] = [await text(alice.page), await text(bob.page)];
    assert.ok(ta.startsWith('Same') && [...ta.slice(4)].sort().join('') === '11112222' && tb === ta,
      `expected Same + the eight characters in one order: ${await all(alice, bob)}`);
    assert.equal(await stored(bob), ta, 'the server holds the same text');
  });

  await check('remote typing before my caret leaves it on the same character', async () => {
    await newDoc(alice, bob, 'Hello world');
    await caretAt(bob.page, 5); // after "Hello"
    await caretAt(alice.page, 0);
    // (Not "> " or ">>> ": at a block's start that is the markdown shortcut of a quote.)
    await alice.page.keyboard.type('::: ', {delay: 40});
    await waitFor(async () => (await text(bob.page)).startsWith('::: Hello'), {message: 'Bob has the remote text'});
    await settle(500);
    await bob.page.keyboard.type('X');
    await settle(1500);
    assert.equal(await text(bob.page), '::: HelloX world', `Bob typed where his caret was; Bob's caret is at ${await ownCaret(bob.page)} (expected 9); ${await all(alice, bob)}`);
  });

  await check('a bold mark survives typing inside it and around it', async () => {
    await newDoc(alice, bob, 'one two three');
    await caretAt(alice.page, 4);
    for (let i = 0; i < 3; i++) await alice.page.keyboard.press('Shift+ArrowRight');
    await alice.page.keyboard.press('Control+b'); // "two" bold
    await settle(1500);
    assert.equal(await boldText(alice.page), 'two', 'setup: Alice made "two" bold');
    await waitFor(async () => (await boldText(bob.page)) === 'two', {message: 'Bob sees "two" bold'});
    await caretAt(bob.page, 6); // inside "two"
    await caretAt(alice.page, 'end');
    await Promise.all([bob.page.keyboard.type('__', {delay: 40}), alice.page.keyboard.type('!!', {delay: 40})]);
    await settle(2500);
    const seen = async () => `Alice ${JSON.stringify(await text(alice.page))} bold ${JSON.stringify(await boldText(alice.page))}, Bob ${JSON.stringify(await text(bob.page))} bold ${JSON.stringify(await boldText(bob.page))}`;
    for (const who of [alice, bob]) {
      assert.ok(await text(who.page) === 'one tw__o three!!' && (await boldText(who.page)).replace(/_/g, '') === 'two', `expected text "one tw__o three!!" with "two" bold: ${await seen()}`);
    }
  });

  await check('a comment anchor stays on its text when someone types before it', async () => {
    await newDoc(alice, bob, 'anchor text here');
    await caretAt(alice.page, 7);
    for (let i = 0; i < 4; i++) await alice.page.keyboard.press('Shift+ArrowRight');
    await alice.page.keyboard.press('ControlOrMeta+Shift+m');
    await settle(800);
    await alice.page.keyboard.type('A thread on the words');
    await alice.page.locator('[data-wc="comment-save-button"]').click();
    await settle(1500);
    const anchored = page => paragraph(page).evaluate(el => [...el.querySelectorAll('[data-comment-tag]')].map(e => e.textContent).join(''));
    assert.equal(await anchored(alice.page), 'text', 'setup: the words are marked for Alice');
    await waitFor(async () => (await anchored(bob.page)) === 'text', {message: 'Bob sees the mark'});
    await caretAt(bob.page, 0);
    await caretAt(alice.page, 'end');
    await Promise.all([bob.page.keyboard.type('>>', {delay: 40}), alice.page.keyboard.type('!!', {delay: 40})]);
    await settle(2500);
    for (const who of [alice, bob]) {
      assert.ok(await anchored(who.page) === 'text' && (await text(who.page)) === '>>anchor text here!!',
        `expected ">>anchor text here!!" with "text" marked: ${who.name} has ${JSON.stringify(await text(who.page))} marked ${JSON.stringify(await anchored(who.page))}`);
    }
  });

  await check('another person\'s caret stays on its character when I type before it', async () => {
    await newDoc(alice, bob, 'Hello world');
    await caretAt(alice.page, 5);
    await settle(1200);
    const first = await othersCaret(bob.page);
    assert.equal(first, 5, `setup: Bob sees Alice's caret after "Hello" (at ${first})`);
    await caretAt(bob.page, 0);
    await bob.page.keyboard.type('>>>>', {delay: 40});
    await settle(2500);
    const seenByBob = await othersCaret(bob.page);
    const ownAlice = await ownCaret(alice.page);
    assert.ok(seenByBob === 9 && ownAlice === 9, `Alice's caret should be at 9 (after ">>>>Hello"): Bob draws it at ${seenByBob}, Alice's own caret is at ${ownAlice}; ${await all(alice, bob)}`);
  });

  await check('control, alone: undo takes back the last typed run only', async () => {
    await newDoc(alice, bob, 'Base ');
    await settle(1500);
    await caretAt(alice.page, 'end');
    await alice.page.keyboard.type('AAA', {delay: 40});
    await settle(1500);
    await alice.page.keyboard.press('Control+z');
    await settle(1500);
    const t = (await text(alice.page)).trimEnd();
    assert.equal(t, 'Base', `Alice has ${JSON.stringify(t)}`);
  });

  await check('undo takes back only my own typing', async () => {
    await newDoc(alice, bob, 'Base ');
    await settle(1500);
    await caretAt(alice.page, 'end');
    await alice.page.keyboard.type('AAA', {delay: 40});
    await settle(1500);
    await caretAt(bob.page, 0);
    await bob.page.keyboard.type('BBB', {delay: 40});
    await settle(2500);
    await alice.page.keyboard.press('Control+z');
    await settle(2500);
    const [ta, tb] = [(await text(alice.page)).trimEnd(), (await text(bob.page)).trimEnd()];
    assert.ok(ta === 'BBBBase' && tb === ta, `expected "BBBBase" (only Alice's AAA taken back): ${await all(alice, bob)}`);
  });
} finally {
  await browser.close();
}
const failed = results.filter(([, ok]) => !ok).length;
console.log(`${failed ? 'FAILED' : 'ok'} co-editing: ${results.length - failed} of ${results.length} hold`);
if (failed) process.exitCode = 1;
