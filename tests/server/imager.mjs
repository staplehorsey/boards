// The image of copied objects: a copy asks for it with imager.presign-object-request under a key
// of its own, uploads the PNG to the answer's address, and the clipboard's <img> reads it back at
// /assets/{key}.
//
//   node tests/server/imager.mjs        (needs a server: see tests/server/lib.mjs)
import {BASE, api, assert, login, run, step} from './lib.mjs';

await run('imager', async browser => {
  const alice = await login(browser, 'Alice');
  const workspace = await alice.page.evaluate(() => window.__boards.workspaceId());
  const key = crypto.randomUUID();
  const bytes = Buffer.from('89504e470d0a1a0a0000000d49484452', 'hex');

  await step('the request is answered with a place to put the image under the key asked for', async () => {
    const reply = await api(alice.page, 'imager.presign-object-request',
      {'request-key': key, 'workspace-id': workspace, 'item-id': crypto.randomUUID()});
    assert.equal(reply['asset-id'], key);
    assert.match(reply['upload-url'], new RegExp(`/assets/${key}\\?token=`));
    const put = await fetch(reply['upload-url'].startsWith('http') ? reply['upload-url'] : BASE + reply['upload-url'],
      {method: 'PUT', body: bytes, headers: {'content-type': 'image/png'}});
    assert.equal(put.status, 200);
  });

  await step('the image is read back at /assets/{key} as a PNG', async () => {
    // Files are read by those who may read them: the signed-in member (the page that pastes it).
    const got = await alice.page.evaluate(async k => {
      const res = await fetch(`/assets/${k}`);
      return {status: res.status, type: res.headers.get('content-type'), bytes: [...new Uint8Array(await res.arrayBuffer())]};
    }, key);
    assert.equal(got.status, 200);
    assert.equal(got.type, 'image/png');
    assert.ok(Buffer.from(got.bytes).equals(bytes));
  });

  await step('a request without a key still gets an id of its own', async () => {
    const reply = await api(alice.page, 'imager.presign-object-request', {'workspace-id': workspace, 'content-type': 'image/png'});
    assert.match(reply['asset-id'], /^[0-9a-f-]{36}$/);
    assert.notEqual(reply['asset-id'], key);
  });
});
