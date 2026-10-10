// Helpers for driving a doc in either build: open a new doc and read its
// structure, the caret and the drawn caret, so scenarios can compare them.
export async function newDoc(page) {
  const before = await page.evaluate(() => document.querySelector('[data-wc=editor-page] [contenteditable=true]')?.id ?? null);
  await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
  await page.waitForTimeout(500);
  await page.locator('[aria-label="Create new..."]').first().click({force: true});
  await page.getByText('Doc', {exact: true}).first().click();
  // (The new doc's editor: its title is empty and has the caret.)
  await page.waitForFunction(before => {
    const s = getSelection();
    const content = document.querySelector('[data-wc=editor-page] [contenteditable=true]');
    const title = content?.querySelector('h1[data-block-id]');
    return content && content.id !== before && s.rangeCount && title && title.innerText.replace(/[⁠ \s]/g, '') === '' && title.contains(s.anchorNode);
  }, before);
}

// Plays doc editing case `c` (parity/lib/doc-cases.mjs) in a new doc titled "T": the differences
// of the blocks and the selection after each key from the recorded ones, as lines.
// With `record`, nothing is compared: each step gets the blocks and the selection seen.
export async function playCase(page, settle, c, {record = false} = {}) {
  // (Copy and paste go through the system clipboard.)
  await page.context().grantPermissions(['clipboard-read', 'clipboard-write']).catch(() => {});
  await newDoc(page);
  await page.keyboard.type('T');
  await page.keyboard.press('Enter');
  await settle();
  const diffs = [];
  for (const step of c.steps) {
    if (step.type !== undefined) await page.keyboard.type(step.type, {delay: 15});
    else if (step.click) await page.locator(step.click).first().click();
    else if (step.paste) await page.evaluate(pasteInto, step.paste);
    else await page.keyboard.press(step.press);
    await settle();
    const d = await page.evaluate(readDoc);
    if (record) { step.blocks = d.blocks; step.selection = d.selection; continue; }
    const label = step.type !== undefined ? `type ${JSON.stringify(step.type)}` : step.click ? `click ${step.click}`
      : step.paste ? `paste ${JSON.stringify(step.paste)}` : `press ${step.press}`;
    if (JSON.stringify(d.blocks) !== JSON.stringify(step.blocks))
      diffs.push(`${label}: blocks ${JSON.stringify(d.blocks)}, expected ${JSON.stringify(step.blocks)}`);
    if (JSON.stringify(d.selection) !== JSON.stringify(step.selection))
      diffs.push(`${label}: selection ${JSON.stringify(d.selection)}, expected ${JSON.stringify(step.selection)}`);
    // The drawn caret is where the selection is.
    if (d.caretRect && d.cursor && (Math.abs(d.caretRect.x - d.cursor.x) > 2 || Math.abs(d.caretRect.y - d.cursor.y) > 2))
      diffs.push(`${label}: the caret is drawn at ${JSON.stringify(d.cursor)}, the selection is at ${JSON.stringify(d.caretRect)}`);
    if (d.caretRect && !d.cursor) diffs.push(`${label}: no caret is drawn`);
    if (diffs.length) break;
  }
  return diffs;
}

// A paste of `data` ({type: content}, as a clipboard holds it) where the focus is, as the browser
// sends it.
export function pasteInto(data) {
  const dt = new DataTransfer();
  for (const [k, v] of Object.entries(data)) dt.setData(k, v);
  (document.activeElement || document.body).dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles: true, cancelable: true}));
}

// The doc as {blocks: [{tag, text, ...}], selection: {anchor: [i, offset], focus}, caretRect, cursor}:
// each block's element and its text; the DOM selection as block index and text offset; and the
// selection's rect against the drawn caret's.
export function readDoc() {
  const content = document.querySelector('[data-wc=editor-page] [contenteditable=true]');
  if (!content) return null;
  // (The original's quote and code block boxes carry ids of their own, "quote-<id>".)
  const blocks = [...content.querySelectorAll('[data-block-id]')]
    .filter(b => /^[0-9a-f]{8}-/.test(b.getAttribute('data-block-id')));
  const describe = b => {
    const o = {tag: b.tagName.toLowerCase(), text: clean(b.innerText).trimEnd()};
    let q = 0;
    for (let e = b.parentElement; e && e !== content; e = e.parentElement) if (e.tagName === 'BLOCKQUOTE') q++;
    if (q) o.quote = q;
    if (b.closest('[role=note]')) o.callout = true;
    const pad = parseFloat(getComputedStyle(b).paddingLeft);
    if (pad) o.pad = Math.round(pad);
    // The text of the block that is bold, italic, struck through or code, by how it is drawn.
    if (!/^h\d$/.test(o.tag) && o.tag !== 'code') {
      const marked = [];
      const walker = document.createTreeWalker(b, NodeFilter.SHOW_TEXT);
      while (walker.nextNode()) {
        const n = walker.currentNode, cs = getComputedStyle(n.parentElement);
        const text = clean(n.data);
        if (!text.trim()) continue;
        const kinds = [+cs.fontWeight >= 600 && 'b', cs.fontStyle === 'italic' && 'i',
                       /line-through/.test(cs.textDecorationLine) && 's', /Monsical|mono/i.test(cs.fontFamily) && 'code'].filter(Boolean);
        if (kinds.length) marked.push(kinds.join('+') + ':' + text);
      }
      if (marked.length) o.marked = marked.join('|');
    }
    const box = b.querySelector('[role=checkbox]');
    if (box) o.checked = box.getAttribute('aria-checked') === 'true';
    return o;
  };
  const clean = s => s.replace(/[⁠​﻿]/g, '');
  const pos = (node, offset) => {
    if (!node || !content.contains(node)) return null;
    const el = node.nodeType === 3 ? node.parentElement : node;
    const block = el.closest('[data-block-id]');
    if (!block) return ['outside'];
    const r = document.createRange();
    r.selectNodeContents(block);
    try { r.setEnd(node, offset); } catch { return [blocks.indexOf(block), '?']; }
    return [blocks.indexOf(block), clean(r.toString()).length];
  };
  const s = getSelection();
  const selection = s.rangeCount ? {anchor: pos(s.anchorNode, s.anchorOffset), focus: pos(s.focusNode, s.focusOffset)} : null;
  let caretRect = null;
  if (s.rangeCount && s.isCollapsed) {
    const rects = s.getRangeAt(0).getClientRects();
    const r = rects.length ? rects[0] : null;
    if (r) caretRect = {x: Math.round(r.left), y: Math.round(r.top), h: Math.round(r.height)};
  }
  const cursor = [...document.querySelectorAll('.synthetic-cursor [role=presentation]')].map(c => c.getBoundingClientRect())
    .filter(r => r.height > 0).map(r => ({x: Math.round(r.left), y: Math.round(r.top), h: Math.round(r.height)}))[0] ?? null;
  return {
    focused: document.activeElement === content || content.contains(document.activeElement),
    blocks: blocks.map(describe),
    selection,
    caretRect,
    cursor,
    caretColor: getComputedStyle(content).caretColor
  };
}
