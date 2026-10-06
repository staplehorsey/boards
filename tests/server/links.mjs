// Link enrichment: link.enrich reads the title of a public web page for the
// editor's link menu, and refuses anything that is not a public web address
// (the server fetches what users type: no loopback, private or link-local
// hosts, no other schemes). The page-reading itself is covered by cargo test
// (links.rs); this checks the action's guards through the API.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/links.mjs
import {api, assert, login, run, step} from './lib.mjs';

await run('links', async browser => {
  const {page} = await login(browser, 'Alice');
  await step('addresses that are not public web pages are refused', async () => {
    for (const url of ['http://127.0.0.1:8297/healthz', 'http://localhost/', 'http://169.254.169.254/latest/meta-data/',
      'http://10.0.0.1/', 'http://[::1]/', 'file:///etc/passwd', 'ftp://example.com/', 'not a url']) {
      await assert.rejects(api(page, 'link.enrich', {url}), /400/, url);
    }
  });
  await step('the action needs a url', async () => {
    await assert.rejects(api(page, 'link.enrich', {}), /400/);
  });
});
