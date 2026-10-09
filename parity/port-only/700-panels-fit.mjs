// Every panel, popover and menu of a board fits small windows: at 1024×640,
// 1280×720 and both at 125% zoom (1024×576 and 819×512 CSS px) each one
// opens inside the window and on top where it shows; nothing else covers the
// vertical toolbar's tools or the navbar's rows; a panel that stays open
// (the comments panel) takes room beside them rather than over them; and a
// menu closes again on Escape or a click outside, as the original's do. The
// backlinks of a board open as a menu under their titlebar button, not as a
// panel over the toolbar.
//
// check() also runs against the reference build for the panels it has (those
// not marked portOnly): it passes there too.

const PANELS = [
  {name: 'zoom menu', open: p => p.getByRole('button', {name: 'Zoom', exact: true}).click(), close: 'outside'},
  {name: 'board menu', open: p => p.locator('[data-wc=titlebar-overflow]').click(), close: 'Escape'},
  {name: 'export', open: p => p.locator('[data-wc=share-menu-button]').click(), close: 'Escape'},
  {name: 'backlinks', open: p => p.locator('[data-wc=backlinks-button]').click(), close: 'Escape', portOnly: true},
  {name: 'backlinks (outside click)', open: p => p.locator('[data-wc=backlinks-button]').click(), close: 'outside', portOnly: true},
  // The reference holds its search box in a transparent layer the size of the pane; the box itself is what shows.
  {name: 'search', open: p => p.getByRole('button', {name: 'Search', exact: true}).click(), close: 'Escape',
   selector: 'input[placeholder="Search workspace"]', up: 300},
  {name: 'all tools', open: p => p.locator('[aria-description="All tools"]').first().click(), close: 'Escape', attached: true},
  {name: 'templates', open: p => p.locator('[aria-description="Template"]').first().click(), close: 'Escape', modal: true,
   selector: '[data-wc="template-browser-modal"]'},
  {name: 'command menu', open: p => p.getByRole('button', {name: 'Open command menu'}).click(), close: 'Escape', modal: true,
   selector: 'input[placeholder="Search commands…"]', up: 300},
  {name: 'comments panel', open: async p => {
    await p.mouse.move(700, 300);
    await p.keyboard.press('ControlOrMeta+k');
    await p.getByRole('dialog').waitFor();
    await p.keyboard.type('comments panel');
    await p.waitForTimeout(300);
    await p.keyboard.press('Enter');
  }, selector: '[data-wc="comments-panel"]', close: null, portOnly: true}
];

const SIZES = [[1024, 640], [1280, 720], [1024, 576], [819, 512]];

// Marks every element now on the page, so what a panel adds can be told apart.
const mark = page => page.evaluate(() => { window.__seen = new WeakSet(document.querySelectorAll('body *')); });

// The boxes the panel added: positioned, visible, sizeable elements that are new, other than full-window layers.
// With a selector, the elements it finds (or, with `up`, their first ancestor at least that wide).
const added = (page, {selector, up}) => page.evaluate(([selector, up]) => {
  const box = e => { const r = e.getBoundingClientRect(); return {x: r.x, y: r.y, w: r.width, h: r.height, right: r.right, bottom: r.bottom}; };
  const widen = e => { while (up && e.parentElement && e.getBoundingClientRect().width < up) e = e.parentElement; return e; };
  const tag = e => { e.setAttribute('data-fit-panel', ''); return e; };
  if (selector) return [...document.querySelectorAll(selector)].map(e => ({...box(tag(widen(e))), what: selector}));
  const vw = innerWidth, vh = innerHeight;
  return [...document.querySelectorAll('body *')].filter(e => {
    if (window.__seen.has(e)) return false;
    const cs = getComputedStyle(e), r = e.getBoundingClientRect();
    return (cs.position === 'fixed' || cs.position === 'absolute') && r.width * r.height > 6000 && cs.visibility !== 'hidden'
      && cs.display !== 'none' && +cs.opacity !== 0 && !(r.width >= vw - 1 && r.height >= vh - 1);
  }).map(e => ({...box(tag(e)), what: `${e.tagName.toLowerCase()}.${String(e.className).slice(0, 40)}`}));
}, [selector || null, up || 0]);

// The toolbar and the navbar, and whether each visible tool and navbar row is the topmost thing at its centre.
const chrome = (page, panels) => page.evaluate(panels => {
  const select = document.querySelector('[aria-description="Select"]');
  // The outermost box around the tools that is still toolbar-wide (it holds the scroll fades too).
  let toolbar = null;
  for (let e = select; e && e !== document.body; e = e.parentElement) {
    const r = e.getBoundingClientRect();
    if (r.width > 90) break;
    if (r.height > 150 && r.width >= 40) toolbar = e;
  }
  const nav = document.querySelector('[id^=navbar]');
  const box = e => { const r = e.getBoundingClientRect(); return {x: r.x, y: r.y, right: r.right, bottom: r.bottom}; };
  const t = toolbar && box(toolbar);
  const covered = [];
  if (!toolbar) return {toolbar: null, nav: nav && box(nav), covered: ['no toolbar on the page'], under: []};
  const hit = (el, root, what) => {
    const r = el.getBoundingClientRect();
    const x = r.x + r.width / 2, y = r.y + r.height / 2;
    if (x < 0 || y < 0 || x > innerWidth || y > innerHeight) return;
    if (root === toolbar && (y < t.y + 4 || y > t.bottom - 4)) return; // scrolled out of the toolbar
    if (panels.some(b => x >= b.x && x <= b.right && y >= b.y && y <= b.bottom)) return; // under the panel itself
    const top = document.elementFromPoint(x, y);
    if (top && !root.contains(top)) covered.push(`${what} under ${top.tagName.toLowerCase()}.${String(top.className).slice(0, 40)}`);
  };
  for (const tool of toolbar.querySelectorAll('[aria-description]')) hit(tool, toolbar, tool.getAttribute('aria-description'));
  for (const row of nav ? nav.querySelectorAll('a') : []) hit(row, nav, 'navbar ' + row.textContent.trim());
  // The panel is on top where it shows: the topmost thing at its centre is inside it.
  const under = panels.filter(b => {
    const top = document.elementFromPoint(b.x + b.w / 2, b.y + Math.min(b.h / 2, 20));
    return !top?.closest('[data-fit-panel]');
  }).map(b => b.what);
  return {toolbar: t, nav: nav && box(nav), covered, under};
}, panels);

const overlaps = (a, b) => a && b && a.x < b.right - 1 && b.x < a.right - 1 && a.y < b.bottom - 1 && b.y < a.bottom - 1;

async function reload(page, settle) {
  await page.reload();
  await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 20000});
  await settle();
}

export async function check(page, settle, {reference = false} = {}) {
  const failures = [];
  for (const [w, h] of SIZES) {
    await page.setViewportSize({width: w, height: h});
    await settle();
    for (const panel of PANELS) {
      if (reference && panel.portOnly) continue;
      const where = `${panel.name} at ${w}×${h}`;
      await mark(page);
      try {
        await panel.open(page);
      } catch (e) {
        failures.push(`${where}: could not open it (${String(e.message).split('\n')[0]})`);
        await reload(page, settle);
        continue;
      }
      await settle();
      await page.waitForTimeout(250);
      const boxes = await added(page, panel);
      if (!boxes.length) { failures.push(`${where}: nothing opened`); continue; }
      const {toolbar, nav, covered, under} = await chrome(page, boxes);
      for (const b of boxes) {
        if (b.x < -1 || b.y < -1 || b.right > w + 1 || b.bottom > h + 1)
          failures.push(`${where}: ${b.what} runs out of the window (${Math.round(b.x)},${Math.round(b.y)} ${Math.round(b.w)}×${Math.round(b.h)})`);
        // A panel that stays open takes its own room; a menu may pass over the toolbar while it is open.
        if (!panel.close && overlaps(b, nav)) failures.push(`${where}: ${b.what} overlaps the navbar`);
        if (!panel.close && overlaps(b, toolbar)) failures.push(`${where}: ${b.what} overlaps the toolbar`);
      }
      for (const u of under) failures.push(`${where}: ${u} is under something else`);
      // Nothing else (an invisible layer, a panel out of place) covers the tools and the navbar rows.
      // (A panel that grows out of the toolbar is the toolbar, for now.)
      if (!panel.modal && !panel.attached) for (const c of covered) failures.push(`${where}: ${c}`);
      if (panel.close === 'Escape') await page.keyboard.press('Escape');
      else if (panel.close === 'outside') await page.mouse.click(Math.round(w * 0.62), Math.round(h * 0.55));
      if (panel.close) {
        await settle();
        await page.waitForTimeout(250);
        const left = (await added(page, panel)).filter(b => !(b.x >= 0 && b.w < 2));
        if (left.length) failures.push(`${where}: still open after ${panel.close === 'Escape' ? 'Escape' : 'a click outside'} (${left[0].what})`);
      }
      // Whatever stays open (the comments panel, a missed close) goes with a reload.
      if (!panel.close || (await added(page, panel)).length) await reload(page, settle);
    }
  }
  return failures;
}

export default {
  async run({page, settle, checkpoint}) {
    // A doc mentioning nothing is enough: the backlinks menu says so.
    await page.setViewportSize({width: 1024, height: 640});
    await settle();
    await checkpoint('small window', {doc: false});
    const failures = await check(page, settle);
    if (failures.length) throw new Error(failures.join(' | '));
  }
};
