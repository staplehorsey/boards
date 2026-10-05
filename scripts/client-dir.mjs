#!/usr/bin/env node
// Assembles the built client into one directory the Boards server can serve
// (CLIENT_DIR): index.html and sw.js from src/html, the shadow-cljs build
// (target/next/js), and the static assets (public/s, public/fonts), linked
// rather than copied so rebuilds show up.
//
//   node scripts/client-dir.mjs [out]      default out: target/server-client
import {mkdir, rm, symlink, copyFile} from 'node:fs/promises';
import path from 'node:path';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const out = path.resolve(process.argv[2] || path.join(ROOT, 'target/server-client'));

await rm(out, {recursive: true, force: true});
await mkdir(out, {recursive: true});
await copyFile(path.join(ROOT, 'src/html/index.html'), path.join(out, 'index.html'));
await copyFile(path.join(ROOT, 'src/html/sw.js'), path.join(out, 'sw.js'));
for (const [name, from] of [['js', 'target/next/js'], ['s', 'public/s'], ['fonts', 'public/fonts']]) {
  await symlink(path.join(ROOT, from), path.join(out, name));
}
console.log(out);
