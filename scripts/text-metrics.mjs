#!/usr/bin/env node
// Measures the board font (Dinsical, public/fonts) as the client's canvas
// measures it (board.text.layout/measure): each character's advance at 100px,
// regular and bold, and the kerning of each pair of printable ASCII
// characters (a pair's width less its two advances). The server sizes what an
// agent makes by these (server/src/agent_text.rs), so a shape it sizes to its
// text is the size the client draws it.
//
//   node scripts/text-metrics.mjs     writes server/src/text_metrics.json
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {launchBrowser} from '../parity/lib/harness.mjs';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const font = await readFile(path.join(ROOT, 'public/fonts/Dinsical[wght]-1025.woff2'));
const chars = [];
for (let c = 32; c < 0x250; c++) if (c < 0x7f || c >= 0xa0) chars.push(String.fromCodePoint(c));
for (const c of '–—‘’‚“”„…•·→←↑↓↔⇒×÷≤≥≠±✓✔✗✕★☆€£¥©®™°§¶†‡′″') chars.push(c);
const ascii = chars.filter(c => c.codePointAt(0) > 32 && c.codePointAt(0) < 0x7f);

const browser = await launchBrowser();
const page = await browser.newPage();
await page.setContent('<html><body></body></html>');
const out = await page.evaluate(async ({font, chars, ascii}) => {
  const face = new FontFace('Dinsical', new Uint8Array(font).buffer, {weight: '300 900'});
  document.fonts.add(await face.load());
  await document.fonts.load('100px Dinsical');
  await document.fonts.load('bold 100px Dinsical');
  const ctx = document.createElement('canvas').getContext('2d');
  const r = n => Math.round(n * 1000) / 1000;
  const measure = (weight) => {
    ctx.font = `${weight === 'bold' ? 'bold ' : ''}100px Dinsical`;
    const advance = {};
    for (const c of chars) advance[c] = r(ctx.measureText(c).width);
    const kern = {};
    for (const a of ascii) for (const b of ascii) {
      const k = ctx.measureText(a + b).width - ctx.measureText(a).width - ctx.measureText(b).width;
      if (Math.abs(k) >= 0.05) kern[a + b] = r(k);
    }
    return {advance, kern};
  };
  return {size: 100, regular: measure('regular'), bold: measure('bold')};
}, {font: [...font], chars, ascii});
await browser.close();
await writeFile(path.join(ROOT, 'server/src/text_metrics.json'), JSON.stringify(out));
console.log(`${chars.length} characters, ${Object.keys(out.regular.kern).length} + ${Object.keys(out.bold.kern).length} kerning pairs`);
