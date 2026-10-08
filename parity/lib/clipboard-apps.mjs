// Pasting what another app (Excalidraw, Miro, Lucidchart, Figma) wrote on the clipboard: the fixtures are
// samples of that data (parity/fixtures/<name>.clip.json: {text, html}), and the expected summaries
// (<name>.expected.json) are what the reference makes of the same paste, recorded with
// parity/fixtures/record-clip.mjs. A summary says what the objects are, where they lie relative to each
// other, their text and their colors; where the whole lies on the board depends on the view.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {items} from './doc.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
export const FIXTURES = path.join(here, '..', 'fixtures');

const bare = v => (typeof v === 'string' ? v.replace(/^:/, '') : v);
const r2 = v => (typeof v === 'number' ? Math.round(v * 100) / 100 : v);

function textOf(content) {
  return Object.values(content ?? {})
    .sort((a, b) => (a.idx < b.idx ? -1 : 1))
    .map(b => (b.content ?? []).map(function walk(n) { return typeof n === 'string' ? n : Array.isArray(n) ? n.slice(1).map(walk).join('') : ''; }).join(''))
    .join('\n');
}

// What a table says: its columns' widths and rows' heights, its head's style and, for each cell, its text,
// marks, alignment and color. `all`: every item of the board (the head and rows are items of their own).
function tableOf(d, all) {
  const short = id => String(id).slice(0, 8); // the explorer shortens ids
  const byX = Object.entries(d.cols ?? {}).sort((a, b) => a[1].x - b[1].x);
  const byY = Object.entries(d.rows ?? {}).sort((a, b) => a[1].y - b[1].y);
  const headId = short(d['head-id']);
  const head = all.find(i => i['item-type'] === 'tb-head' && short(i['item-id']) === headId);
  const rows = Object.fromEntries(all.filter(i => i['item-type'] === 'tb-row' && short(i.data?.['head-id']) === headId).map(i => [short(i['item-id']), i.data]));
  const cell = (row, col) => {
    const cells = rows[short(row)]?.cells ?? {};
    const c = Object.entries(cells).find(([id]) => short(id) === short(col))?.[1];
    if (!c) return null;
    return {text: textOf(c.blocks), marks: [...(c.marks ?? [])].map(bare).sort(), align: bare(c['text-align']) ?? null, color: bare(c.color) ?? null, deco: bare(c.deco) ?? null};
  };
  return {
    cols: byX.map(([, c]) => r2(c.width)), rows: byY.map(([, r]) => r2(r.height)),
    head: Object.fromEntries(Object.entries(head?.data?.['head-style'] ?? {}).map(([k, v]) => [k, bare(v)]).sort()),
    style: Object.fromEntries(Object.entries(head?.data?.['table-style'] ?? {}).map(([k, v]) => [k, bare(v)]).sort()),
    cells: byY.map(([row]) => byX.map(([col]) => cell(row, col)))
  };
}

// `objects`: the data maps of the board's objects; `all`: every item, for what the objects keep in items.
export function summarize(objects, all = []) {
  const live = objects.filter(d => d && d.rect);
  const ox = Math.min(...live.map(d => d.rect.x)), oy = Math.min(...live.map(d => d.rect.y));
  const out = live.map(d => {
    const s = d.style ?? {};
    const e = {
      type: bare(d['object-type']), text: textOf(d.content) || (typeof d.text === 'string' ? d.text : ''),
      rect: [r2(d.rect.x - ox), r2(d.rect.y - oy), r2(d.rect.width), r2(d.rect.height)],
      shape: bare(d['shape-type']) ?? null, angle: d.angle ?? null,
      style: Object.fromEntries(Object.entries(s).map(([k, v]) => [k, bare(v)]).sort()),
      parented: d['parent-object-id'] != null
    };
    if (e.type === 'fresh-table') e.table = tableOf(d, all);
    if (e.type === 'connector') {
      e.ends = [bare(d['from-endpoint']) ?? null, bare(d['to-endpoint']) ?? null];
      e.kind = bare(d['connector-type']);
      e.bound = [d['from-id'] != null, d['to-id'] != null];
    }
    return e;
  });
  return out.sort((a, b) => JSON.stringify(a) < JSON.stringify(b) ? -1 : 1);
}

export function readFixture(name) {
  const clip = JSON.parse(fs.readFileSync(path.join(FIXTURES, `${name}.clip.json`), 'utf8'));
  const expectedFile = path.join(FIXTURES, `${name}.expected.json`);
  const raw = fs.existsSync(expectedFile) ? fs.readFileSync(expectedFile, 'utf8').trim() : '';
  return {clip, expected: raw ? JSON.parse(raw) : null};
}

// Puts the fixture on the clipboard as the app writes it and pastes it in the middle of the view.
export async function pasteClip(page, clip) {
  await page.context().grantPermissions(['clipboard-read', 'clipboard-write']).catch(() => {});
  await page.evaluate(async ({text, html}) => {
    const items = {'text/plain': new Blob([text ?? ''], {type: 'text/plain'})};
    if (html) items['text/html'] = new Blob([html], {type: 'text/html'});
    await navigator.clipboard.write([new ClipboardItem(items)]);
  }, clip);
  await page.mouse.move(700, 500);
  await page.keyboard.press('ControlOrMeta+v');
}

// Pastes each fixture (parity/fixtures/<name>.clip.json) into the board, one after the other, and checks
// that the objects it made are what the reference made of it (<name>.expected.json).
export async function checkPastes({page, checkpoint, settle}, names) {
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await page.waitForTimeout(600);
  for (const name of names) {
    const {clip, expected} = readFixture(name);
    assert.ok(expected, `${name} has what the reference made of it`);
    await page.mouse.click(1380, 940);
    await page.keyboard.press('Escape');
    await pasteClip(page, clip);
    await page.waitForTimeout(1200);
    const all = await items(page);
    const mine = all.filter(i => i['item-type'] === 'object' && !i.deleted);
    // Each paste adds to the board: the objects of this paste are the last ones added.
    const these = mine.slice(-expected.length).map(i => i.data);
    assert.deepEqual(summarize(these, all), expected, name);
    // A stroke is drawn where its rect is (not where it was drawn on the other app's canvas).
    for (const d of these.filter(d => bare(d['object-type']) === 'freehand')) {
      const m = /^M(-?[\d.]+),(-?[\d.]+)/.exec(d.gfx?.[1]?.d ?? '');
      assert.ok(m, `${name}: a stroke is drawn`);
      const [x, y] = [Number(m[1]), Number(m[2])];
      assert.ok(x >= d.rect.x && x <= d.rect.x + d.rect.width && y >= d.rect.y && y <= d.rect.y + d.rect.height, `${name}: a stroke is drawn in its rect`);
    }
    await checkpoint(name, {doc: false});
    for (let i = 0; i < 4; i++) {
      await page.keyboard.press('Escape');
      await page.keyboard.press('ControlOrMeta+a');
      await page.keyboard.press('Delete');
      await settle();
    }
  }
}
