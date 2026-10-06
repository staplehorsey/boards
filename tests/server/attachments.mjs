// Images and files on a board, against the server: the picker adds them, the
// uploads go through attachment.initiate-upload / complete-upload and
// bucket.presign, a second person sees them, and the files can be read back.
//
//   node tests/server/attachments.mjs        (needs a server: see tests/server/lib.mjs)
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const png = page => page.evaluate(async () => {
  const canvas = document.createElement('canvas');
  canvas.width = 300; canvas.height = 200;
  const g = canvas.getContext('2d');
  g.fillStyle = '#7cc4ff'; g.fillRect(0, 0, 300, 200);
  g.fillStyle = '#4f9d69'; g.beginPath(); g.moveTo(0, 200); g.lineTo(120, 40); g.lineTo(240, 200); g.fill();
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
  return Array.from(new Uint8Array(await blob.arrayBuffer()));
});

const attachments = page => objects(page).then(os => os.filter(o => o.attachment && !o.deleted));

await run('attachments', async browser => {
  const alice = await login(browser, 'Alice');
  let bob;
  await alice.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});

  await step('Alice adds an image: a picture at its own size, stored by the server', async () => {
    const bytes = await png(alice.page);
    await alice.page.locator('input[id^="upload-image-"]').first()
      .setInputFiles({name: 'mountains.png', mimeType: 'image/png', buffer: Buffer.from(bytes)});
    const [image] = await waitFor(async () => {
      const found = (await attachments(alice.page)).filter(o => o.attachment.state === 'completed');
      return found.length ? found : null;
    }, {message: 'the image, completed'});
    assert.equal(image.attachment['mime-type'], 'image/png');
    assert.deepEqual(image.attachment.metadata['natural-size'], {width: 300, height: 200});
    assert.deepEqual([image.rect.width, image.rect.height], [300, 200]);
    assert.ok(image.rendered);
    const thumbnail = image.attachment.metadata['thumbnail-url'];
    assert.match(thumbnail, /\/assets\/[0-9a-f-]{36}$/);
    // Files are read as the person signed in, who may read the board they belong to.
    const res = await alice.page.request.get(thumbnail.startsWith('http') ? thumbnail : BASE + thumbnail);
    assert.equal(res.status(), 200);
    assert.ok((await res.body()).byteLength > 100, 'the thumbnail has bytes');
    // Uploaded files are never run as pages.
    assert.match(res.headers()['content-security-policy'], /sandbox/);
    assert.equal(res.headers()['x-content-type-options'], 'nosniff');
    // Not by someone with no access.
    assert.equal((await fetch(thumbnail.startsWith('http') ? thumbnail : BASE + thumbnail)).status, 404);
  });

  await step('a file of two parts is joined and can be downloaded', async () => {
    const big = Buffer.alloc(11 * 1024 * 1024, 7);
    await alice.page.keyboard.press('Escape');
    await alice.page.locator('input[id^="upload-file-"]').first()
      .setInputFiles({name: 'big.bin', mimeType: 'application/octet-stream', buffer: big});
    const file = await waitFor(async () =>
      (await attachments(alice.page)).find(o => o.attachment['file-name'] === 'big.bin' && o.attachment.state === 'completed'),
    {timeout: 30000, message: 'big.bin, completed'});
    const {url} = await api(alice.page, 'attachment.download', {'attachment-id': file.attachment['attachment-id'], 'workspace-id': await alice.page.evaluate(() => window.__boards.workspaceId())});
    const res = await alice.page.request.get(url);
    assert.equal(res.status(), 200);
    const got = Buffer.from(await res.body());
    assert.equal(got.length, big.length);
    assert.ok(got.equals(big), 'the joined file is the file');
  });

  await step('Bob, in the workspace, sees both and reads the image', async () => {
    const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
    const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'bob@test.dev'});
    bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
    const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
    await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: 'Bob on the board'});
    const seen = await waitFor(async () => {
      const found = (await attachments(bob.page)).filter(o => o.attachment.state === 'completed');
      return found.length >= 2 ? found : null;
    }, {message: 'both attachments at Bob'});
    assert.ok(seen.every(o => o.rendered));
  });

  await step('the server refuses a file over its limit and an upload that is not the member\'s', async () => {
    const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
    await assert.rejects(api(alice.page, 'attachment.initiate-upload', {
      'workspace-id': workspaceId, 'attachment-id': crypto.randomUUID(), 'content-type': 'application/zip',
      'file-name': 'huge.zip', 'file-size': 70 * 1024 * 1024, 'num-of-parts': 7}), /413/);
    // Parts can't be completed before they are uploaded.
    const id = crypto.randomUUID();
    await api(alice.page, 'attachment.initiate-upload', {
      'workspace-id': workspaceId, 'attachment-id': id, 'content-type': 'text/plain', 'file-name': 'a.txt', 'file-size': 3, 'num-of-parts': 1});
    await assert.rejects(api(alice.page, 'attachment.complete-upload', {'attachment-id': id, 'workspace-id': workspaceId}), /400/);
    // Someone outside the workspace can't complete or read it.
    const carol = await login(browser, 'Carol');
    await assert.rejects(api(carol.page, 'attachment.complete-upload', {'attachment-id': id}), /403/);
    await assert.rejects(api(carol.page, 'attachment.download', {'attachment-id': id}), /404|403/);
    await carol.ctx.close();
  });
});
