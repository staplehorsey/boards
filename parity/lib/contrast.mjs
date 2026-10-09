// Text contrast audit for the color modes: every visible element with its own
// text is checked against the background actually painted behind it (the
// elements under its centre, composited top-down until one is opaque).
// Returns the offenders: [{text, ratio, fg, bg, path}] with ratio below `min`.
// Disabled controls and placeholders are exempt, as WCAG exempts inactive UI;
// `skip` is a selector of more to leave out, `root` one of where to look.

export async function auditContrast(page, {min = 4.5, root = null, skip = null} = {}) {
  return page.evaluate(({min, root, skip}) => {
    const cvs = document.createElement('canvas');
    cvs.width = cvs.height = 1;
    const ctx = cvs.getContext('2d', {willReadFrequently: true});
    const rgba = css => {
      ctx.clearRect(0, 0, 1, 1);
      ctx.fillStyle = '#000';
      ctx.fillStyle = css;
      ctx.fillRect(0, 0, 1, 1);
      const [r, g, b, a] = ctx.getImageData(0, 0, 1, 1).data;
      return [r, g, b, a / 255];
    };
    const over = ([r, g, b, a], [R, G, B]) => [r * a + R * (1 - a), g * a + G * (1 - a), b * a + B * (1 - a)];
    const lum = c => {
      const [r, g, b] = c.map(v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; });
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    };
    const ratio = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
    const opacity = el => { let o = 1; for (let e = el; e && e.nodeType === 1; e = e.parentElement) o *= Number(getComputedStyle(e).opacity); return o; };
    const backdrop = (el, x, y) => {
      const layers = [];
      for (const e of document.elementsFromPoint(x, y)) {
        if (e !== el && el.contains(e)) continue;
        const s = getComputedStyle(e);
        const c = rgba(s.backgroundColor);
        if (c[3] > 0) layers.push(c.map((v, i) => i === 3 ? v * Number(s.opacity) : v));
        if (c[3] * Number(s.opacity) >= 0.99) break;
      }
      let bg = [255, 255, 255];
      for (const l of layers.reverse()) bg = over(l, bg);
      return bg;
    };
    const clipped = (el, x, y) => {
      for (let e = el.parentElement; e && e !== document.documentElement; e = e.parentElement) {
        const s = getComputedStyle(e);
        if (s.overflowX === 'visible' && s.overflowY === 'visible' && s.clipPath === 'none') continue;
        const r = e.getBoundingClientRect();
        if (x < r.left || x >= r.right || y < r.top || y >= r.bottom) return true;
      }
      return false;
    };
    const describe = el => {
      const parts = [];
      for (let e = el; e && e !== document.body && parts.length < 4; e = e.parentElement)
        parts.unshift(e.tagName.toLowerCase() + (e.dataset?.wc ? `[data-wc=${e.dataset.wc}]` : e.getAttribute('aria-label') ? `[aria-label="${e.getAttribute('aria-label')}"]` : ''));
      return parts.join('>');
    };
    const scope = root ? document.querySelector(root) : document.body;
    const offenders = [];
    for (const el of scope ? scope.querySelectorAll('*') : []) {
      if (el.closest('svg, canvas, [aria-hidden="true"]') || (skip && el.closest(skip))) continue;
      const own = [...el.childNodes].filter(n => n.nodeType === 3).map(n => n.textContent).join('').trim();
      if (!own) continue;
      if (el.closest('[disabled], [aria-disabled="true"]')) continue;
      const s = getComputedStyle(el);
      if (s.visibility !== 'visible' || s.display === 'none') continue;
      const r = el.getBoundingClientRect();
      if (r.width < 2 || r.height < 2) continue;
      const x = Math.min(Math.max(r.left + Math.min(r.width / 2, 8), 0), innerWidth - 1);
      const y = Math.min(Math.max(r.top + r.height / 2, 0), innerHeight - 1);
      if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) continue;
      const o = opacity(el);
      if (o < 0.05) continue;
      // Only text that is shown: not scrolled or clipped away by an ancestor,
      // and not under another element (pointer-events:none text is checked
      // against its ancestors only).
      if (clipped(el, x, y)) continue;
      const top = document.elementFromPoint(x, y);
      if (!top || !(el === top || el.contains(top) || top.contains(el))) continue;
      const bg = backdrop(el, x, y);
      const fgc = rgba(s.color);
      const fg = over([fgc[0], fgc[1], fgc[2], fgc[3] * o], bg);
      const q = ratio(fg, bg);
      if (q < min) offenders.push({text: own.slice(0, 40), ratio: Math.round(q * 100) / 100,
                                   fg: fg.map(Math.round).join(','), bg: bg.map(Math.round).join(','), path: describe(el)});
    }
    return offenders;
  }, {min, root, skip});
}

// The luminance of the page's painted background at (x, y), 0 (black) .. 1 (white).
export async function backgroundLuminance(page, x, y) {
  const png = await page.screenshot({clip: {x, y, width: 1, height: 1}});
  return page.evaluate(async b64 => {
    const img = new Image();
    img.src = 'data:image/png;base64,' + b64;
    await img.decode();
    const c = document.createElement('canvas');
    c.width = c.height = 1;
    const ctx = c.getContext('2d');
    ctx.drawImage(img, 0, 0);
    const [r, g, b] = ctx.getImageData(0, 0, 1, 1).data;
    return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255;
  }, png.toString('base64'));
}
