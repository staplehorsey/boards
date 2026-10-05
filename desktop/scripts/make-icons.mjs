#!/usr/bin/env node
// Renders the app icon (desktop/build/icon.png, 1024×1024) from the client's
// favicon, public/s/images/boards-favicon.svg, with the root package's
// Playwright Chromium. electron-builder makes the .icns and .ico from it.
//   node scripts/make-icons.mjs
import {readFile, mkdir} from 'node:fs/promises';
import {existsSync} from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';

const DESKTOP = path.resolve(new URL('..', import.meta.url).pathname);
const ROOT = path.resolve(DESKTOP, '..');
const {chromium} = createRequire(path.join(ROOT, 'package.json'))('playwright');
const svg = await readFile(path.join(ROOT, 'public/s/images/boards-favicon.svg'), 'utf8');
const executablePath = process.env.CHROME_PATH || ['/opt/pw-browsers/chromium'].find(p => existsSync(p));

const browser = await chromium.launch({executablePath});
const page = await browser.newPage({viewport: {width: 1024, height: 1024}});
// macOS icons leave a margin around the artwork; the favicon's rounded square
// already insets itself by 2/32.
await page.setContent(`<html><body style="margin:0;background:transparent">
  <div style="width:1024px;height:1024px;display:flex;align-items:center;justify-content:center">
    <div style="width:920px;height:920px">${svg.replace('<svg ', '<svg width="920" height="920" ')}</div>
  </div></body></html>`);
await mkdir(path.join(DESKTOP, 'build'), {recursive: true});
await page.screenshot({path: path.join(DESKTOP, 'build/icon.png'), omitBackground: true});
await browser.close();
console.log('wrote build/icon.png');
