// Group commit (server/src/commit.rs): writes to a workspace that arrive
// together are committed together. One that fails (here: it names an item of
// another workspace) fails alone: every other write in its batch is written,
// whole, and acknowledged; the failed one is answered with its error and
// nothing of it is written. Acknowledged writes are all there, in stag order
// of their acknowledgements per socket.
//
//   node tests/server/group-commit.mjs     (needs a server: see tests/server/lib-api.mjs)
//   (perf/crash-test.mjs kills a server mid-batch.)
import WebSocket from 'ws';
import {BASE, assert, transit, uuid, user, run, step} from './lib-api.mjs';

const alice = user('Alice');
const sticky = (parent, id = uuid()) => ({'item-id': id, 'parent-id': parent, 'item-type': 'object',
  data: transit({'object-type': ':simple-note', text: 'x'}), title: ''});

function socket(me, w) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`${BASE.replace(/^http/, 'ws')}/api/events.sub?workspace-id=${w}`, {headers: {'x-dev-user': me.email}});
    const answers = [];
    const waiting = [];
    ws.on('message', d => {
      const m = JSON.parse(d);
      if (m.type === 'hello') resolve(s);
      if (m.type === 'written' || m.type === 'error') {
        const next = waiting.shift();
        if (next) next(m); else answers.push(m);
      }
    });
    ws.on('error', reject);
    const s = {
      ws,
      // Writes `items`; the answer (written or error), in order.
      write: items => { ws.send(JSON.stringify({type: 'write', items})); return new Promise(r => answers.length ? r(answers.shift()) : waiting.push(r)); },
    };
  });
}

await run('group-commit', async () => {
  const w = await alice.workspace();
  const other = await alice.workspace('Elsewhere');
  const section = id => alice.call('items.sync', {'workspace-id': id, since: 0}).then(r => r.items.find(i => i['item-type'] === 'section')['item-id']);
  const [mine, theirs] = [await section(w), await section(other)];
  const board = {'item-id': uuid(), 'parent-id': mine, 'item-type': 'file', title: 'B', data: transit({'file-type': ':board', title: 'B'})};
  await alice.write(w, [board]);
  const foreign = sticky(theirs);
  const otherBoard = {'item-id': uuid(), 'parent-id': theirs, 'item-type': 'file', title: 'O', data: transit({'file-type': ':board', title: 'O'})};
  await alice.write(other, [otherBoard, {...foreign, 'parent-id': otherBoard['item-id']}]);

  await step('one write failing in a batch fails alone; the others are written whole', async () => {
    const sockets = await Promise.all(Array.from({length: 8}, () => socket(alice, w)));
    const writes = [];
    for (let round = 0; round < 10; round++) {
      // Many at once, one of them bad (another workspace's item, with good ones beside it).
      sockets.forEach((s, k) => {
        const items = [sticky(board['item-id']), sticky(board['item-id']), sticky(board['item-id'])];
        const bad = round % 2 === 0 && k === 3;
        if (bad) items.push(foreign);
        writes.push({bad, items, answer: s.write(items)});
      });
    }
    for (const x of writes) x.answer = await x.answer;
    const have = new Map((await alice.call('items.sync', {'workspace-id': w, since: 0})).items.map(i => [i['item-id'], i]));
    for (const x of writes) {
      const present = x.items.filter(i => have.has(i['item-id']) && i['item-id'] !== foreign['item-id']).length;
      if (x.bad) {
        assert.equal(x.answer.type, 'error', 'the bad write is refused');
        assert.equal(present, 0, 'nothing of it is written');
      } else {
        assert.equal(x.answer.type, 'written', `a good write is acknowledged: ${JSON.stringify(x.answer)}`);
        assert.equal(present, x.items.length, 'and written whole');
        assert.ok(x.items.every(i => have.get(i['item-id']).stag <= x.answer.stag), 'at or before the stag it was acknowledged with');
      }
    }
    assert.ok(writes.some(x => x.bad));
    sockets.forEach(s => s.ws.close());
  });
});
