// Unit tests of the main process's pure helpers: node --test test/*.test.mjs
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {mkdtempSync, mkdirSync, writeFileSync} from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {createRequire} from 'node:module';

const require = createRequire(import.meta.url);
const {resolveAppFile, boardsFilesIn, normalizeServerUrl, mimeType, CSP, originOf, APP_ORIGIN, desktopLinkTarget, desktopLinksIn} = require('../lib/files.cjs');
const {Settings, restorableBounds, MAX_RECENT} = require('../lib/settings.cjs');

const root = mkdtempSync(path.join(os.tmpdir(), 'boards-desktop-'));
mkdirSync(path.join(root, 'js'));
writeFileSync(path.join(root, 'index.html'), '<!doctype html>');
writeFileSync(path.join(root, 'js/main.js'), '');
writeFileSync(path.join(os.tmpdir(), 'secret.txt'), 'x');

test('app files resolve inside the app folder only', () => {
  assert.equal(resolveAppFile(root, '/js/main.js'), path.join(root, 'js/main.js'));
  assert.equal(resolveAppFile(root, '/'), path.join(root, 'index.html'));
  assert.equal(resolveAppFile(root, '/untitled-board-9Rw3f4qpkwvFXgLd8MCpDR'), path.join(root, 'index.html'), 'app routes');
  assert.equal(resolveAppFile(root, '/js/missing.js'), null);
  assert.equal(resolveAppFile(root, '/../secret.txt'), null, 'dot segments stay in root');
  assert.equal(resolveAppFile(root, '/%2e%2e/%2e%2e/secret.txt'), null);
  assert.equal(resolveAppFile(root, '/js/%00main.js'), null);
  assert.equal(resolveAppFile(root, '/%E0%A4%A'), null);
});

test('mime types and the content security policy', () => {
  assert.match(mimeType('a/main.js'), /^text\/javascript/);
  assert.equal(mimeType('x.woff2'), 'font/woff2');
  assert.equal(mimeType('x.unknown'), 'application/octet-stream');
  assert.match(CSP, /script-src 'self'(;|$)/);
  assert.doesNotMatch(CSP, /unsafe-eval/);
  assert.match(CSP, /object-src 'none'/);
});

test('.boards files on a command line', () => {
  const file = path.join(root, 'Plan.boards');
  writeFileSync(file, 'PK');
  assert.deepEqual(boardsFilesIn(['/usr/bin/boards', '--flag', file, path.join(root, 'missing.boards'), path.join(root, 'index.html')]), [file]);
});

test('server addresses', () => {
  assert.equal(normalizeServerUrl('boards.example.com'), 'https://boards.example.com/');
  assert.equal(normalizeServerUrl(' http://localhost:8080/w/acme#x '), 'http://localhost:8080/w/acme');
  assert.equal(normalizeServerUrl('file:///etc/passwd'), null);
  assert.equal(normalizeServerUrl('javascript:alert(1)'), null);
  assert.equal(normalizeServerUrl('https://user:pw@example.com'), null);
  assert.equal(normalizeServerUrl(''), null);
});

test('origins: the app page is boards://app, not an opaque origin', () => {
  assert.equal(originOf('boards://app/board/x?y=1'), APP_ORIGIN);
  assert.equal(originOf(new URL('boards://app/')), APP_ORIGIN);
  assert.notEqual(originOf('boards://other/'), APP_ORIGIN);
  assert.equal(originOf('https://boards.example.com/a'), 'https://boards.example.com');
  assert.equal(originOf('file:///etc/passwd'), null);
  assert.equal(originOf('not a url'), null);
});

test('open-in-desktop links', () => {
  const page = 'https://boards.example.com/plan-abc123?x=1';
  assert.equal(desktopLinkTarget('boards://open?url=' + encodeURIComponent(page)), page);
  assert.equal(desktopLinkTarget('boards://open?url=' + encodeURIComponent('http://localhost:8080/')), 'http://localhost:8080/');
  assert.equal(desktopLinkTarget('boards://open?url=' + encodeURIComponent('javascript:alert(1)')), null);
  assert.equal(desktopLinkTarget('boards://open?url=' + encodeURIComponent('file:///etc/passwd')), null);
  assert.equal(desktopLinkTarget('boards://open?url=boards.example.com'), null, 'a full http(s) address only');
  assert.equal(desktopLinkTarget('boards://app/'), null);
  assert.equal(desktopLinkTarget('https://boards.example.com/'), null);
  assert.deepEqual(desktopLinksIn(['/usr/bin/boards', '--flag', 'boards://open?url=' + encodeURIComponent(page)]), [page]);
});

test('recent servers', () => {
  const settings = new Settings(path.join(root, 'settings.json'));
  for (let i = 0; i < MAX_RECENT + 2; i++) settings.addRecentServer(`https://s${i}.example.com/`);
  settings.addRecentServer('https://s3.example.com/');
  const again = new Settings(path.join(root, 'settings.json'));
  const urls = again.recentServers().map(s => s.url);
  assert.equal(urls.length, MAX_RECENT);
  assert.equal(urls[0], 'https://s3.example.com/');
  assert.equal(new Set(urls).size, urls.length);
  again.clearRecentServers();
  assert.deepEqual(new Settings(path.join(root, 'settings.json')).recentServers(), []);
});

test('settings clear (Reset App Data)', () => {
  const file = path.join(root, 'clear.json');
  const settings = new Settings(file);
  settings.set('interfaceScale', 1.25);
  settings.clear();
  assert.equal(settings.get('interfaceScale', 1), 1);
  assert.equal(new Settings(file).get('interfaceScale', 1), 1);
});

test('window bounds restore only onto a connected display', () => {
  const displays = [{workArea: {x: 0, y: 0, width: 1920, height: 1080}}];
  assert.deepEqual(restorableBounds({x: 100, y: 80, width: 1200, height: 800}, displays), {x: 100, y: 80, width: 1200, height: 800});
  assert.equal(restorableBounds({x: 4000, y: 80, width: 1200, height: 800}, displays), null, 'display gone');
  assert.deepEqual(restorableBounds({x: 10, y: 10, width: 200, height: 100}, displays), {x: 10, y: 10, width: 800, height: 560});
  assert.equal(restorableBounds(undefined, displays), null);
});
