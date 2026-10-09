// What placing an object leaves, in server mode (with the server's answers to the writes
// arriving as the user types): a new rectangle, sticky and text each have the keyboard with
// the caret drawn before the placeholder; what is typed goes in, in a color that reads on the
// object's fill in light and in dark mode, and the caret stays at the end of it once the
// server has the text. Original: the editor a new object opens (I1f with the editor's
// theme: editor-text-color, the placeholder rule and --color-cursor).
//
//   BOARDS_URL=http://localhost:8903 node tests/server/creation-ui.mjs
//   (ACK_DELAY=200 for writes answered late)
import {assert, login, run, step, tool, waitFor} from './lib.mjs';

const luminance = ([r, g, b]) => {
  const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; };
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
};
const contrast = (a, b) => { const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };

// A CSS color, or the pixel at a viewport point, as [r, g, b].
const rgbOf = (page, css) => page.evaluate(c => {
  const ctx = Object.assign(document.createElement('canvas'), {width: 1, height: 1}).getContext('2d');
  ctx.fillStyle = '#000'; ctx.fillStyle = c; ctx.fillRect(0, 0, 1, 1);
  return [...ctx.getImageData(0, 0, 1, 1).data.slice(0, 3)];
}, css);
async function pixel(page, [x, y]) {
  const png = await page.screenshot({clip: {x, y, width: 1, height: 1}});
  return page.evaluate(async b64 => {
    const img = new Image(); img.src = 'data:image/png;base64,' + b64; await img.decode();
    const ctx = Object.assign(document.createElement('canvas'), {width: 1, height: 1}).getContext('2d');
    ctx.drawImage(img, 0, 0);
    return [...ctx.getImageData(0, 0, 1, 1).data.slice(0, 3)];
  }, png.toString('base64'));
}

const editor = page => page.evaluate(() => {
  const a = document.activeElement, s = getSelection();
  const ed = a?.closest?.('[id^=editor-]');
  const cursor = document.querySelector('.synthetic-cursor > div');
  const ph = document.querySelector('[style*=--placeholder-content]');
  return {
    editing: !!(a?.isContentEditable && ed),
    collapsed: s.rangeCount ? s.isCollapsed : null,
    offset: s.rangeCount ? s.focusOffset : null,
    text: a?.isContentEditable ? a.innerText.replace(/[⁠ \n]/g, '') : null,
    cursor: cursor ? getComputedStyle(cursor).backgroundColor : null,
    color: ed ? getComputedStyle(ed).getPropertyValue('--color-text').trim() : null,
    placeholder: ph ? getComputedStyle(ph, '::after').content : null
  };
});

// [tool, where it is clicked, a point inside the object off its text, placeholder]
const CASES = [
  ['Diagram shapes', [600, 400], [530, 370], '"Add text"'],
  ['Sticky note', [600, 400], [600, 560], '"Add text"'],
  ['Text', [600, 400], [600, 470], '"Add text"']
];

await run('creation-ui', async browser => {
  const {page} = await login(browser, 'Ada');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 5000}).catch(() => {});
  for (const scheme of ['light', 'dark']) {
    await page.emulateMedia({colorScheme: scheme});
    for (const [name, at, inside, placeholder] of CASES) {
      await step(`${name} (${scheme}): the caret before the placeholder, text that reads on the fill`, async () => {
        await tool(page, name);
        await page.mouse.click(...at);
        await waitFor(async () => (await editor(page)).editing, {message: 'the editor has the keyboard'})
          .catch(async e => { if (process.env.SHOT) await page.screenshot({path: process.env.SHOT}); throw e; });
        await waitFor(async () => (await editor(page)).placeholder === placeholder, {message: 'the placeholder'});
        const s = await editor(page);
        assert.equal(s.collapsed, true, 'a caret');
        assert.ok(s.cursor && (await rgbOf(page, s.cursor)).some(v => v > 0), `the caret is drawn (${s.cursor})`);
        const fill = await pixel(page, inside);
        const ratio = contrast(await rgbOf(page, s.color), fill);
        assert.ok(ratio >= 3, `the text color ${s.color} reads on ${fill} (${ratio.toFixed(2)})`);
        await page.keyboard.type('Hello');
        // The server has the text (its answer came back), and the caret is still after it.
        await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).some(o => !o.deleted && o.text.includes('Hello')),
                      {message: 'the server has the text'});
        await page.keyboard.type(' there');
        await waitFor(async () => (await editor(page)).text === 'Hello there', {message: 'the text typed in order'});
        const after = await editor(page);
        assert.equal(after.collapsed, true);
        assert.equal(after.color, s.color, 'the typed text keeps the color');
        await page.keyboard.press('Escape');
        await waitFor(async () => !(await editor(page)).editing, {message: 'the editing ends'});
        // The object, still selected, is deleted, which leaves the board empty for the next.
        await page.keyboard.press('Delete');
        await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).every(o => o.deleted), {message: 'the board is empty again'});
      });
    }
  }
});
