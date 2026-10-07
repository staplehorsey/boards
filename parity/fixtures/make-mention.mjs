#!/usr/bin/env node
// Derives the `mention` fixture from `basic`: its sticky's text names the board
// itself with a mention ([:ref {:item-id board} "Untitled board"]).
//   node parity/fixtures/make-mention.mjs
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import transit from 'transit-js';
import {fileURLToPath} from 'node:url';

const dir = path.dirname(fileURLToPath(import.meta.url));
const basic = JSON.parse(await readFile(path.join(dir, 'basic.json'), 'utf8'));
const handlers = {DateTime: v => ({__dt: v})};
const reader = transit.reader('json', {handlers: {DateTime: v => ({__dt: String(v)}), paper: v => v}});
const writer = transit.writer('json', {handlers: transit.map([Object, transit.makeWriteHandler({tag: () => 'DateTime', rep: v => v.__dt, stringRep: v => v.__dt})])});
const items = reader.read(basic.data);
const kw = transit.keyword;
let board = null;
for (const it of items) if (String(it.get(kw('item-type'))) === ':file') board = it.get(kw('item-id'));
for (const it of items) {
  if (String(it.get(kw('item-type'))) !== ':object') continue;
  const data = it.get(kw('data'));
  if (!data || String(data.get(kw('object-type'))) !== ':simple-note') continue;
  const content = data.get(kw('content'));
  content.forEach((block) => {
    const ref = [kw('ref'), transit.map([kw('item-id'), board]), 'Untitled board'];
    block.set(kw('content'), ['Fixture ', ref]);
  });
}
basic.data = writer.write(items);
await writeFile(path.join(dir, 'mention.json'), JSON.stringify(basic));
console.log('wrote mention.json');
