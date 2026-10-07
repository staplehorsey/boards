#!/usr/bin/env node
// Builds the client and copies it into desktop/app, the files the desktop app
// serves under boards://app/:
//
//   app/index.html     src/html/index.html
//   app/js/main.js     an optimized (shadow-cljs release) build of src/cljs
//   app/s/, app/fonts/ public/s (without the spelling dictionaries, which the
//                      client doesn't load) and public/fonts
//
//   node scripts/copy-client.mjs              release build, then copy
//   node scripts/copy-client.mjs --skip-build reuse the last release build
//
// (The development build in target/next evaluates code at runtime, which the
// app's content security policy forbids, so the app always uses a release.)
import {execFileSync} from 'node:child_process';
import {cp, mkdir, rm, stat, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {buildInfo, closureDefines} from '../../scripts/version.mjs';

const DESKTOP = path.resolve(new URL('..', import.meta.url).pathname);
const ROOT = path.resolve(DESKTOP, '..');
const APP = path.join(DESKTOP, 'app');
const RELEASE = path.join(ROOT, 'target/desktop/js');
const args = process.argv.slice(2);
const exists = file => stat(file).then(() => true, () => false);
const info = await buildInfo();

if (!args.includes('--skip-build') || !(await exists(path.join(RELEASE, 'main.js')))) {
  console.log('Building the client (shadow-cljs release)…');
  execFileSync('npx', ['shadow-cljs', 'release', 'app', '--config-merge', `{:output-dir "target/desktop/js" :closure-defines ${closureDefines(info)}}`],
    {cwd: ROOT, stdio: 'inherit', shell: process.platform === 'win32'});
}

await rm(APP, {recursive: true, force: true});
await mkdir(APP, {recursive: true});
await cp(path.join(ROOT, 'src/html/index.html'), path.join(APP, 'index.html'));
await cp(RELEASE, path.join(APP, 'js'), {recursive: true, filter: src => !src.endsWith('manifest.edn')});
await cp(path.join(ROOT, 'public/s'), path.join(APP, 's'), {
  recursive: true,
  filter: src => !src.includes(`${path.sep}dictionaries`)
});
await cp(path.join(ROOT, 'public/fonts'), path.join(APP, 'fonts'), {recursive: true});
await writeFile(path.join(APP, 'BUILD.json'), JSON.stringify({...info, client: 'release'}, null, 2));
console.log(`Copied the client into ${path.relative(ROOT, APP)}/`);
