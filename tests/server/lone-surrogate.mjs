// A write carrying half of a character (a lone UTF-16 surrogate, as Backspace after an emoji once
// left in a doc) made the whole message unreadable to the server: the write was dropped with an
// error the client ignored, and its browser stayed diverged from everyone else, silently (found by
// parity/fuzz.mjs in server mode). The server reads the half as U+FFFD, stores the write, gives the
// writer back what it stored and tells everyone.
//
//   BOARDS_URL=http://localhost:8906 node tests/server/lone-surrogate.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

await run('lone-surrogate', async browser => {
  const a = await login(browser, 'Half');
  const b = await login(browser, 'Half');
  const tree = page => page.evaluate(() => window.__boards.tree());
  const section = (await tree(a.page)).find(t => t.type === 'section') || (await tree(a.page)).find(t => t.type === 'folder');
  assert.ok(section, 'a section to write into');
  const id = crypto.randomUUID();

  // Writes as the client sends them: transit text in a JSON message (JSON.stringify writes half a
  // character as the escape \udXXX, which the server's JSON reader can't hold in a string).
  const send = (page, items) => page.evaluate(items => new Promise((resolve, reject) => {
    const ws = new WebSocket(`ws://${location.host}/api/events.sub?workspace-id=${window.__boards.workspaceId()}`);
    ws.onerror = () => reject(new Error('socket error'));
    ws.onopen = () => ws.send(JSON.stringify({type: 'write', items}));
    ws.onmessage = m => {
      const msg = JSON.parse(m.data);
      if (msg.type === 'written' || msg.type === 'error') { ws.close(); resolve(msg); }
    };
    setTimeout(() => reject(new Error('no answer')), 10000);
  }), items);
  const transit = title => JSON.stringify(['^ ', '~:title', title]);

  let reply;
  await step('a write with half a character is taken, not refused', async () => {
    reply = await send(a.page, [{'item-id': id, 'parent-id': section.id, 'item-type': 'folder',
      data: transit('Half \ud83d here'), title: 'Half \ud83d here', deleted: false}]);
    assert.equal(reply.type, 'written', `answered ${JSON.stringify(reply).slice(0, 300)}`);
  });

  await step('the writer is given what was stored (the half read as U+FFFD)', async () => {
    const back = (reply.merged || []).find(i => i['item-id'] === id);
    assert.ok(back, 'the stored item comes back to the writer');
    assert.ok(JSON.parse(back.data).includes('Half \ufffd here'), `stored as ${back.data}`);
  });

  await step('everyone gets it', async () => {
    await waitFor(async () => (await tree(b.page)).some(t => t.id === id && t.title === 'Half \ufffd here'), {message: 'the folder in the other browser'});
  });

  await step('a diff with half a character is taken too', async () => {
    const diff = JSON.stringify(['^ ', '~:ow', ['^ ', '~:title', 'Diff \udc00 half']]);
    const r = await send(a.page, [{'item-id': id, 'parent-id': section.id, 'item-type': 'folder',
      diff, base: reply.stag, title: 'Diff \udc00 half', deleted: false}]);
    assert.equal(r.type, 'written', `answered ${JSON.stringify(r).slice(0, 300)}`);
    await waitFor(async () => (await tree(b.page)).some(t => t.id === id && t.title === 'Diff \ufffd half'), {message: 'the diff in the other browser'});
  });
});
