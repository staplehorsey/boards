// Link enrichment: link.enrich reads the title, description, icon and picture
// of a public web page, for the editor's link menu and for link objects, and
// refuses anything that is not a public web address (the server fetches what
// users type: no loopback, private or link-local hosts, no other schemes).
//
//   node tests/server/links.mjs                         (a normal server: the guards)
//   LINK_STUB_PORT=38298 node tests/server/links.mjs    (a server started with
//     LINK_ENRICH_ALLOW_PRIVATE=1: reads a local stub page, and a new link
//     object takes its title and icon)
import http from 'node:http';
import {api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const stubPort = process.env.LINK_STUB_PORT;
// A 1x1 png.
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==', 'base64');
const stub = stubPort && http.createServer((req, res) => {
  if (req.url === '/redirect') { res.writeHead(302, {location: '/page'}); return res.end(); }
  if (req.url === '/page') {
    res.writeHead(200, {'content-type': 'text/html; charset=utf-8'});
    return res.end('<html><head><title>Stub &amp; Page</title><meta name="description" content="A page for tests">'
      + '<link rel="icon" href="/icon.png"><meta property="og:image" content="/pic.png"></head><body>hi</body></html>');
  }
  if (req.url === '/icon.png' || req.url === '/pic.png') { res.writeHead(200, {'content-type': 'image/png'}); return res.end(PNG); }
  res.writeHead(404); res.end();
}).listen(Number(stubPort));

await run('links', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  if (!stub) {
    await step('addresses that are not public web pages are refused', async () => {
      for (const url of ['http://127.0.0.1:8297/healthz', 'http://localhost/', 'http://169.254.169.254/latest/meta-data/',
        'http://10.0.0.1/', 'http://[::1]/', 'http://[64:ff9b::7f00:1]/', 'file:///etc/passwd', 'ftp://example.com/', 'not a url']) {
        await assert.rejects(api(page, 'link.enrich', {url}), /400/, url);
      }
    });
    await step('the action needs a url', async () => {
      await assert.rejects(api(page, 'link.enrich', {}), /400/);
    });
    return;
  }

  const base = `http://127.0.0.1:${stubPort}`;
  await step('a page\'s title and description are read, through a redirect', async () => {
    const r = await api(page, 'link.enrich', {url: `${base}/redirect`});
    assert.equal(r.title, 'Stub & Page');
    assert.equal(r.description, 'A page for tests');
    assert.equal(r.url, `${base}/page`);
    assert.equal(r.icon, null, 'no assets unless asked');
  });
  await step('the icon and picture come back as data URIs when asked', async () => {
    const r = await api(page, 'link.enrich', {url: `${base}/page`, 'assets?': true});
    assert.match(r.icon, /^data:image\/png;base64,/);
    assert.match(r.image, /^data:image\/png;base64,/);
  });
  await step('a page that is not found answers no title', async () => {
    const r = await api(page, 'link.enrich', {url: `${base}/missing`});
    assert.equal(r.title, null);
  });
  await step('a new link object takes its page\'s title and icon', async () => {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Link"]').first().click();
    await page.waitForTimeout(500);
    await page.keyboard.type(`${base}/page`);
    await page.keyboard.press('Enter');
    await waitFor(async () => (await objects(page)).some(o => o.link?.title === 'Stub & Page'), {message: 'the link\'s title'});
    const link = (await objects(page)).find(o => o.link).link;
    assert.match(link.icon, /^data:image\/png/);
    // The page has a picture: the link is a card.
    assert.equal((await objects(page)).find(o => o.link).rect.width, 280);
  });
});
stub?.close();
