// Pasting what another app (Excalidraw, Miro, Lucidchart, Figma) wrote on the clipboard: the fixtures are
// samples of that data (parity/fixtures/<name>.clip.json: {text, html}), and the expected summaries
// (<name>.expected.json) are what the reference makes of the same paste, recorded with
// parity/fixtures/record-clip.mjs. A summary says what the objects are, where they lie relative to each
// other, their text and their colors; where the whole lies on the board depends on the view.
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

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

// `objects`: the data maps of the board's objects.
export function summarize(objects) {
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
