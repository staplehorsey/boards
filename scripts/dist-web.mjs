#!/usr/bin/env node
// `npm run dist:web`: the standalone web edition (docs/DISTRIBUTION.md), a
// folder of static files for any CDN or static host. No server: boards are
// kept in the browser (IndexedDB), and the service worker keeps the app
// working offline.
//
//   node scripts/dist-web.mjs [--base /boards] [--out dist/web] [--skip-build] [--no-dictionaries]
//
// Out (served at the root of an origin, e.g. https://boards.example.com/, or
// with --base /boards from that folder of it: upload dist/web's contents to
// https://example.com/boards/):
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
// The sub-path: '' (the root) or '/boards' (no trailing slash). The client
// gets it as app.base/path; the static files' absolute paths are rewritten.
const BASE = option('--base', '').replace(/\/+$/, '');
if (BASE && !/^(\/[A-Za-z0-9._~-]+)+$/.test(BASE)) {
  console.error(`--base is a path like /boards, not ${BASE}`);
  process.exit(2);
}
const at = p => BASE + p;
const OUT = path.resolve(ROOT, option('--out', 'dist/web'));
const BUILD = path.join(ROOT, 'target/web/js');
const info = await buildInfo();

if (!flag('--skip-build')) {
  console.log(`Building the client ${info.version} (shadow-cljs release)…`);
  await rm(BUILD, {recursive: true, force: true});
  const defines = closureDefines(info).replace(/}$/, ` app.base/path ${JSON.stringify(BASE)}}`);
  const merge = `{:output-dir "target/web/js" :asset-path "${at('/js')}" :module-hash-names 8 :closure-defines ${defines}}`;
  execFileSync('npx', ['shadow-cljs', 'release', 'app', '--config-merge', merge],
    {cwd: ROOT, stdio: 'inherit', shell: process.platform === 'win32'});
  await writeFile(path.join(BUILD, 'base.txt'), BASE);
}
const builtBase = await readFile(path.join(BUILD, 'base.txt'), 'utf8').catch(() => '');
if (builtBase !== BASE) throw new Error(`The last build was for base "${builtBase}": run without --skip-build.`);

// Absolute paths in static text ("/s/…", url(/fonts/…), src="/js/…") under the base.
const rebase = text => BASE ? text.replace(/(["'(=])\/(s|fonts|js)\//g, `$1${BASE}/$2/`) : text;

// The hashed module file shadow-cljs wrote (manifest.edn names it; the
// directory has only the release's files after the rm above).
const main = (await readdir(BUILD)).find(f => /^main\.[0-9A-F]+\.js$/i.test(f));
if (!main) throw new Error(`No hashed main module in ${path.relative(ROOT, BUILD)}: run without --skip-build.`);
const mainHash = createHash('sha256').update(await readFile(path.join(BUILD, main))).digest('hex').slice(0, 12);

await rm(OUT, {recursive: true, force: true});
await mkdir(path.join(OUT, 'js'), {recursive: true});
await writeFile(path.join(OUT, 'js', main), rebase(await readFile(path.join(BUILD, main), 'utf8')));
await cp(path.join(ROOT, 'public/s'), path.join(OUT, 's'), {
  recursive: true,
  filter: src => !(flag('--no-dictionaries') && src.includes(`${path.sep}dictionaries`))
});
await cp(path.join(ROOT, 'public/fonts'), path.join(OUT, 'fonts'), {recursive: true});
if (BASE) {
  for (const css of await readdir(path.join(OUT, 's/css'))) {
    const file = path.join(OUT, 's/css', css);
    await writeFile(file, rebase(await readFile(file, 'utf8')));
  }
}

const index = await readFile(path.join(ROOT, 'src/html/index.html'), 'utf8');
if (!index.includes('src="/js/main.js"')) throw new Error('src/html/index.html no longer loads /js/main.js');
await writeFile(path.join(OUT, 'index.html'),
  rebase(index.replace('src="/js/main.js"', `src="/js/${main}"`))
       .replace('<meta charset="utf-8">', `<meta charset="utf-8"><meta name="boards-version" content="${info.version}">`));

const sw = await readFile(path.join(ROOT, 'src/html/sw.js'), 'utf8');
for (const needle of ["'/js/main.js'", "'boards-next-static-v1'", "const BASE = '';"]) {
  if (!sw.includes(needle)) throw new Error(`src/html/sw.js no longer has ${needle}`);
}
await writeFile(path.join(OUT, 'sw.js'),
  sw.replace("'/js/main.js'", `'/js/${main}'`)
    .replace("'boards-next-static-v1'", `'boards-web-${info.version}-${mainHash}'`)
    .replace("const BASE = '';", `const BASE = ${JSON.stringify(BASE)};`));

await writeFile(path.join(OUT, 'version.json'), JSON.stringify({...info, base: BASE, main: at(`/js/${main}`)}, null, 2) + '\n');
// Netlify and Cloudflare Pages read these at the root of the site: with a
// base, merge them into the site's own (their paths include the base).
await writeFile(path.join(OUT, '_redirects'), `${at('/*')} ${at('/index.html')} 200\n`);
await writeFile(path.join(OUT, '_headers'), [
  at('/js/*'),
  '  Cache-Control: public, max-age=31536000, immutable',
  at('/s/*'),
  '  Cache-Control: public, max-age=86400',
  at('/fonts/*'),
  '  Cache-Control: public, max-age=31536000, immutable',
  at('/index.html'),
  '  Cache-Control: no-cache',
  at('/sw.js'),
  '  Cache-Control: no-cache',
  // Under a base, the worker also serves the library's uploads (/local/assets/).
  ...(BASE ? ['  Service-Worker-Allowed: /'] : []),
  at('/version.json'),
  '  Cache-Control: no-cache',
  at('/*'),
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
console.log(BASE
  ? `Serve it at ${BASE}/ of an HTTPS origin (or localhost), routing unknown paths under it to ${BASE}/index.html, and sending Service-Worker-Allowed: / with ${BASE}/sw.js.`
  : 'Serve it at the root of an HTTPS origin (or localhost), routing unknown paths to /index.html.');
