#!/usr/bin/env node
// `npm run dist:web`: the standalone web edition (docs/DISTRIBUTION.md), a
// folder of static files for any CDN or static host. No server: boards are
// kept in the browser (IndexedDB), and the service worker keeps the app
// working offline.
//
//   node scripts/dist-web.mjs [--out dist/web] [--skip-build] [--no-dictionaries]
//
// Out (served at the root of an origin, e.g. https://boards.example.com/):
//   index.html          points at the hashed main module
//   js/main.<hash>.js   an optimized (shadow-cljs release) build of src/cljs
//   sw.js               the service worker, its cache named after the build
//   s/, fonts/          public/s and public/fonts (file names already hashed)
//   version.json        {name, version, protocol, build, builtAt}
//   _redirects          SPA fallback (Netlify, Cloudflare Pages)
//   _headers            caching: immutable for hashed files, revalidate the rest
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {cp, mkdir, readFile, readdir, rm, stat, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {buildInfo, closureDefines} from './version.mjs';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const args = process.argv.slice(2);
const flag = name => args.includes(name);
const option = (name, fallback) => {
  const i = args.indexOf(name);
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback;
};
if (flag('--base')) {
  // Every path in the client is absolute (/s/…, /js/…, /sw.js): see
  // docs/DISTRIBUTION.md, "Sub-path deployments".
  console.error('dist:web builds for the root of an origin; a sub-path base is not supported yet.');
  process.exit(2);
}
const OUT = path.resolve(ROOT, option('--out', 'dist/web'));
const BUILD = path.join(ROOT, 'target/web/js');
const info = await buildInfo();

if (!flag('--skip-build')) {
  console.log(`Building the client ${info.version} (shadow-cljs release)…`);
  await rm(BUILD, {recursive: true, force: true});
  const merge = `{:output-dir "target/web/js" :asset-path "/js" :module-hash-names 8 :closure-defines ${closureDefines(info)}}`;
  execFileSync('npx', ['shadow-cljs', 'release', 'app', '--config-merge', merge],
    {cwd: ROOT, stdio: 'inherit', shell: process.platform === 'win32'});
}

// The hashed module file shadow-cljs wrote (manifest.edn names it; the
// directory has only the release's files after the rm above).
const main = (await readdir(BUILD)).find(f => /^main\.[0-9A-F]+\.js$/i.test(f));
if (!main) throw new Error(`No hashed main module in ${path.relative(ROOT, BUILD)}: run without --skip-build.`);
const mainHash = createHash('sha256').update(await readFile(path.join(BUILD, main))).digest('hex').slice(0, 12);

await rm(OUT, {recursive: true, force: true});
await mkdir(path.join(OUT, 'js'), {recursive: true});
await cp(path.join(BUILD, main), path.join(OUT, 'js', main));
await cp(path.join(ROOT, 'public/s'), path.join(OUT, 's'), {
  recursive: true,
  filter: src => !(flag('--no-dictionaries') && src.includes(`${path.sep}dictionaries`))
});
await cp(path.join(ROOT, 'public/fonts'), path.join(OUT, 'fonts'), {recursive: true});

const index = await readFile(path.join(ROOT, 'src/html/index.html'), 'utf8');
if (!index.includes('src="/js/main.js"')) throw new Error('src/html/index.html no longer loads /js/main.js');
await writeFile(path.join(OUT, 'index.html'),
  index.replace('src="/js/main.js"', `src="/js/${main}"`)
       .replace('<meta charset="utf-8">', `<meta charset="utf-8"><meta name="boards-version" content="${info.version}">`));

const sw = await readFile(path.join(ROOT, 'src/html/sw.js'), 'utf8');
for (const needle of ["'/js/main.js'", "'boards-next-static-v1'"]) {
  if (!sw.includes(needle)) throw new Error(`src/html/sw.js no longer has ${needle}`);
}
await writeFile(path.join(OUT, 'sw.js'),
  sw.replace("'/js/main.js'", `'/js/${main}'`)
    .replace("'boards-next-static-v1'", `'boards-web-${info.version}-${mainHash}'`));

await writeFile(path.join(OUT, 'version.json'), JSON.stringify({...info, main: `/js/${main}`}, null, 2) + '\n');
await writeFile(path.join(OUT, '_redirects'), '/* /index.html 200\n');
await writeFile(path.join(OUT, '_headers'), [
  '/js/*',
  '  Cache-Control: public, max-age=31536000, immutable',
  '/s/*',
  '  Cache-Control: public, max-age=86400',
  '/fonts/*',
  '  Cache-Control: public, max-age=31536000, immutable',
  '/index.html',
  '  Cache-Control: no-cache',
  '/sw.js',
  '  Cache-Control: no-cache',
  '/version.json',
  '  Cache-Control: no-cache',
  '/*',
  '  X-Content-Type-Options: nosniff',
  '  Referrer-Policy: strict-origin-when-cross-origin',
  ''
].join('\n'));

const size = async dir => {
  let total = 0;
  for (const entry of await readdir(dir, {withFileTypes: true})) {
    const file = path.join(dir, entry.name);
    total += entry.isDirectory() ? await size(file) : (await stat(file)).size;
  }
  return total;
};
console.log(`Web edition ${info.version} in ${path.relative(ROOT, OUT)}/ (${(await size(OUT) / 1048576).toFixed(1)} MB, main ${main}).`);
console.log('Serve it at the root of an HTTPS origin (or localhost), routing unknown paths to /index.html.');
