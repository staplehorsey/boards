// What placing an object leaves: for each way of creating one (cards too), in light and in dark mode, the
// new object is selected, the tool is back to Select, the editor has the keyboard with the caret
// drawn (in the cursor color) before the placeholder, and the text and placeholder colors are
// readable on the object's fill. Typing goes in that color; Escape ends the editing with the
// object still selected. The checks hold on the reference build as on ours.
import {tool, drag, rest} from '../lib/ui.mjs';

// [name, create (page), a board point inside the object off its text, empty placeholder?]
const PATHS = [
  ['rectangle', async page => { await tool(page, 'Diagram shapes'); await page.mouse.click(700, 500); }, [630, 470], 'Add text'],
  ['rectangle dragged', async page => { await tool(page, 'Diagram shapes'); await drag(page, [600, 400], [850, 600]); }, [615, 415], 'Add text'],
  ['ellipse by key', async page => { await page.mouse.move(700, 500); await page.keyboard.press('o'); await page.mouse.click(700, 500); }, [675, 525], 'Add text'],
  ['sticky', async page => { await tool(page, 'Sticky note'); await page.mouse.click(700, 500); }, [700, 600], 'Add text'],
  ['text', async page => { await tool(page, 'Text'); await page.mouse.click(700, 500); }, [700, 560], 'Add text'],
  ['section', async page => { await tool(page, 'Section'); await page.mouse.click(700, 500); }, [800, 650], 'Section name'],
  ['connector', async page => { await tool(page, 'Connector'); await drag(page, [500, 500], [900, 600]); }, [400, 300], 'Add text'],
  ['mind map', async page => { await tool(page, 'Mind map'); await page.mouse.click(700, 500); }, null, null],
  // (Last: the cards mode's toolbar has no shapes; the loop goes back to the diagram mode.)
  ['card', async page => { await page.locator('[aria-description="Card mode"]').first().click(); await tool(page, 'Add card'); await page.mouse.click(700, 500); }, [900, 545], 'Add title']
];

// A CSS color as [r, g, b] (0-255), through a canvas (which takes oklch too).
const rgbOf = (page, css) => page.evaluate(c => {
  const ctx = Object.assign(document.createElement('canvas'), {width: 1, height: 1}).getContext('2d');
  ctx.fillStyle = '#000'; ctx.fillStyle = c; ctx.fillRect(0, 0, 1, 1);
  return [...ctx.getImageData(0, 0, 1, 1).data.slice(0, 3)];
}, css);

const luminance = ([r, g, b]) => {
  const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; };
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
};
const contrast = (a, b) => { const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };

// The pixel at a viewport point, from a screenshot.
async function pixel(page, [x, y]) {
  const png = await page.screenshot({clip: {x, y, width: 1, height: 1}});
  return page.evaluate(async b64 => {
    const img = new Image(); img.src = 'data:image/png;base64,' + b64; await img.decode();
    const ctx = Object.assign(document.createElement('canvas'), {width: 1, height: 1}).getContext('2d');
    ctx.drawImage(img, 0, 0);
    return [...ctx.getImageData(0, 0, 1, 1).data.slice(0, 3)];
  }, png.toString('base64'));
}

const editorState = page => page.evaluate(() => {
  const a = document.activeElement, s = getSelection();
  const ed = a?.closest?.('[id^=editor-]');
  const cursor = document.querySelector('.synthetic-cursor > div');
  const ph = document.querySelector('[style*=--placeholder-content]');
  return {
    editing: !!(a?.isContentEditable && ed),
    active: a ? a.tagName + (a.isContentEditable ? '[ce]' : '') : null,
    sel: JSON.stringify(window.__parity.document().selected),
    collapsed: s.rangeCount ? s.isCollapsed : null,
    selected: s.toString(),
    tool: [...document.querySelectorAll('[aria-description].us-79b3c251')].map(e => e.getAttribute('aria-description')).join(','),
    cursor: cursor ? getComputedStyle(cursor).backgroundColor : null,
    text: ed ? getComputedStyle(ed).getPropertyValue('--color-text').trim() : null,
    placeholder: ph ? getComputedStyle(ph, '::after').content : null,
    placeholderColor: ph ? getComputedStyle(ph, '::after').color : null,
    blocks: ed ? ed.querySelectorAll('[id^=content-] > *').length + ':' + (ed.querySelector('[id^=content-]')?.innerText ?? '').slice(0, 20) : null
  };
});

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 5000}).catch(() => {});
    await settle();
    const failures = [];
    const check = (ok, what) => { if (!ok) failures.push(what); };
    for (const scheme of ['light', 'dark']) {
      await page.emulateMedia({colorScheme: scheme});
      await settle();
      for (const [name, create, inside, placeholder] of PATHS) {
        const at = `${name} (${scheme})`;
        await create(page);
        await settle();
        // The editor mounts, and its placeholder shows once it has measured the new object.
        await page.waitForFunction(() => document.activeElement?.isContentEditable, null, {timeout: 3000}).catch(() => {});
        if (placeholder) await page.waitForFunction(() => { const ph = document.querySelector('[style*=--placeholder-content]'); return ph && getComputedStyle(ph, '::after').content.length > 2; }, null, {timeout: 3000}).catch(() => {});
        const s = await editorState(page);
        check(s.editing, `${at}: the editor has the keyboard (active ${s.active}, tool ${s.tool}, selected ${s.sel})`);
        check(s.tool === 'Select', `${at}: the tool is back to Select (is ${s.tool})`);
        check(s.cursor && (await rgbOf(page, s.cursor)).some(v => v > 0) && !/, 0\)$/.test(s.cursor), `${at}: the caret is drawn (${s.cursor})`);
        if (placeholder) {
          check(s.collapsed === true, `${at}: a caret, not a selection`);
          check(s.placeholder === `"${placeholder}"`, `${at}: the placeholder shows (${s.placeholder} ${s.blocks})`);
          const fill = await pixel(page, inside);
          const text = await rgbOf(page, s.text);
          check(contrast(text, fill) >= 3, `${at}: text ${s.text} is readable on ${fill} (${contrast(text, fill).toFixed(2)})`);
          const [pr, pg, pb] = await rgbOf(page, s.placeholderColor);
          check([pr, pg, pb].join() !== fill.join(), `${at}: the placeholder differs from the fill`);
        } else {
          check(s.collapsed === false && s.selected === 'Mind map', `${at}: its default text is selected (${JSON.stringify(s.selected)})`);
        }
        await page.keyboard.type('Ab');
        await settle();
        const typed = await editorState(page);
        check(typed.editing && typed.text === s.text, `${at}: the typed text keeps the color`);
        await page.keyboard.press('Escape');
        await settle();
        const done = await editorState(page);
        check(!done.editing, `${at}: Escape ends the editing`);
        // The object, still selected, is deleted: the next one starts on an empty board. (A reload
        // would replay the same ids, which the reference remembers.)
        await page.keyboard.press('Delete');
        await settle();
        if (name === 'card') { await page.locator('[aria-description="Diagram mode"]').first().click(); await settle(); }
        const left = await page.evaluate(() => document.querySelectorAll('.us-79b3c251').length);
        check(left > 0, `${at}: the toolbar is still there`);
      }
    }
    await rest(page);
    await checkpoint('done', {doc: false});
    if (failures.length) throw new Error(failures.join('; '));
  }
};
