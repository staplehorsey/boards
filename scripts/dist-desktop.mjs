#!/usr/bin/env node
// `npm run dist:desktop`: the desktop edition's installers
// (docs/DISTRIBUTION.md), with the root package.json's version.
//
//   node scripts/dist-desktop.mjs [--linux] [--mac] [--win] [--dir] [-- <electron-builder args>]
//
// Without a platform flag it builds for this OS. Out: desktop/release/
// (AppImage and deb on Linux; dmg and zip on macOS; an NSIS installer on
// Windows). Signing comes from the environment (desktop/electron-builder.yml);
// without it the builds are unsigned. --dir only packs (no installer), for a
// quick check.
import {execFileSync} from 'node:child_process';
import {existsSync} from 'node:fs';
import path from 'node:path';
import {buildInfo} from './version.mjs';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const DESKTOP = path.join(ROOT, 'desktop');
const argv = process.argv.slice(2);
const split = argv.indexOf('--');
const args = split >= 0 ? argv.slice(0, split) : argv;
const extra = split >= 0 ? argv.slice(split + 1) : [];
const shell = process.platform === 'win32';
const run = (cmd, cmdArgs, cwd = ROOT) => execFileSync(cmd, cmdArgs, {cwd, stdio: 'inherit', shell});
const info = await buildInfo();

if (!existsSync(path.join(DESKTOP, 'node_modules/electron-builder'))) {
  run('npm', ['--prefix', 'desktop', 'install', '--no-audit', '--no-fund']);
}
run('node', ['scripts/copy-client.mjs'], DESKTOP);

const platforms = ['--linux', '--mac', '--win'].filter(p => args.includes(p));
const builderArgs = [
  ...platforms,
  ...(args.includes('--dir') ? ['--dir'] : []),
  `-c.extraMetadata.version=${info.version}`,
  ...extra
];
console.log(`Packaging Boards ${info.version}: electron-builder ${builderArgs.join(' ')}`);
run('npx', ['electron-builder', ...builderArgs], DESKTOP);
console.log(`Desktop installers in ${path.relative(ROOT, path.join(DESKTOP, 'release'))}/`);
