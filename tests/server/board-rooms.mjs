// Rooms per board (server/src/hub.rs, ws.rs): a socket that says which
// boards it has open (`rooms=1`, {"type":"rooms"}) hears their objects as
// they change, and of another board's only that it changed (once, until it
// opens boards again); everything else in the workspace as before. A socket
// that doesn't say hears everything, as before. A board in a private team's
// section can't be opened by those outside it, nor is its change told.
//
//   node tests/server/board-rooms.mjs     (needs a server: see tests/server/lib-api.mjs)
import WebSocket from 'ws';
import {BASE, assert, join, user, transit, uuid, boardWrite, run, step} from './lib-api.mjs';

const alice = user('Alice');
const bob = user('Bob');
await bob.call('account.get-user');

const sticky = (parent, text = 'Note', id = uuid()) => ({'item-id': id, 'parent-id': parent, 'item-type': 'object',
  data: transit({'object-type': ':simple-note', text}), title: ''});

// A socket that keeps what it hears; `next(pred)` waits for a message.
function connect(me, query) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`${BASE.replace(/^http/, 'ws')}/api/events.sub?${query}`, {headers: {'x-dev-user': me.email}});
    const heard = [];
    const waiting = [];
    ws.on('message', d => {
      const m = JSON.parse(d);
      heard.push(m);
      for (const w of [...waiting]) if (w.pred(m)) { waiting.splice(waiting.indexOf(w), 1); w.resolve(m); }
      if (m.type === 'hello') resolve(s);
    });
    ws.on('error', reject);
    const s = {
      ws, heard,
      send: msg => ws.send(JSON.stringify(msg)),
      next: (pred, ms = 3000) => new Promise((res, rej) => {
        const found = heard.find(pred);
        if (found) return res(found);
        const w = {pred, resolve: res};
        waiting.push(w);
        setTimeout(() => { if (waiting.includes(w)) { waiting.splice(waiting.indexOf(w), 1); rej(new Error('nothing heard')); } }, ms);
      }),
      // Items heard (ids), and those with `board-id`.
      ids: () => heard.filter(m => m.type === 'items').flatMap(m => m.items.map(i => i['item-id'])),
      clear: () => heard.splice(0),
    };
  });
}
const settle = () => new Promise(r => setTimeout(r, 400));

await run('board-rooms', async () => {
  const w = await alice.workspace();
  await join(alice, w, bob);
  const section = (await alice.call('items.sync', {'workspace-id': w, since: 0})).items.find(i => i['item-type'] === 'section')['item-id'];
  const a = boardWrite({parent: section, title: 'A'});
  const b = boardWrite({parent: section, title: 'B'});
  await alice.write(w, [a.item, b.item]);
  const {'section-id': secretSection} = await alice.call('team.create', {'workspace-id': w, name: 'Secret', private: true, 'private?': true});
  const secret = boardWrite({parent: secretSection, title: 'Secret'});
  await alice.write(w, [secret.item]);

  const whole = await connect(alice, `workspace-id=${w}`);
  const rooms = await connect(bob, `rooms=1&workspace-id=${w}`);

  await step('a socket opens the boards it may see, with the stag they start from', async () => {
    rooms.send({type: 'rooms', 'board-ids': [a.id, secret.id]});
    const opened = await rooms.next(m => m.type === 'opened');
    assert.deepEqual(opened['board-ids'], [a.id], 'not the private team\'s board');
    assert.equal(typeof opened.at[a.id], 'number');
  });

  let toldFrom;
  await step('it hears the objects of its board; of another, once, that it changed', async () => {
    rooms.clear(); whole.clear();
    const onA = sticky(a.id), onB = sticky(b.id), onB2 = sticky(b.id), onSecret = sticky(secret.id);
    await alice.write(w, [onA]);
    await alice.write(w, [onB]);
    await alice.write(w, [onB2]);
    await alice.write(w, [onSecret]);
    const heardA = await rooms.next(m => m.type === 'items' && m.items.some(i => i['item-id'] === onA['item-id']));
    assert.equal(heardA['board-id'], a.id);
    const changed = await rooms.next(m => m.type === 'changed');
    assert.deepEqual(changed['board-ids'], [b.id]);
    toldFrom = changed.stag;
    await settle();
    assert.equal(rooms.heard.filter(m => m.type === 'changed').length, 1, 'told once');
    for (const o of [onB, onB2, onSecret]) assert.ok(!rooms.ids().includes(o['item-id']), 'not the objects of other boards');
    // The socket that hears the whole workspace: all of it, as before (but the private team's).
    for (const o of [onA, onB, onB2, onSecret]) assert.ok(whole.ids().includes(o['item-id']));
    assert.ok(!whole.heard.some(m => m['board-id']), 'no board-id for it');
  });

  await step('opening the board, it reads what it was told of, then hears it', async () => {
    rooms.clear();
    rooms.send({type: 'rooms', 'board-ids': [b.id]});
    const opened = await rooms.next(m => m.type === 'opened');
    assert.deepEqual(opened['board-ids'], [b.id]);
    const caught = await bob.call('items.sync', {'workspace-id': w, since: toldFrom - 1});
    assert.equal(caught.items.filter(i => i['parent-id'] === b.id && i['item-type'] === 'object').length, 2);
    const onB = sticky(b.id), onA = sticky(a.id);
    await alice.write(w, [onB]);
    await alice.write(w, [onA]);
    assert.equal((await rooms.next(m => m.type === 'items' && m.items.some(i => i['item-id'] === onB['item-id'])))['board-id'], b.id);
    assert.deepEqual((await rooms.next(m => m.type === 'changed'))['board-ids'], [a.id], 'told again, after opening boards');
  });

  await step('an object moved to its board is heard where it was too', async () => {
    const o = sticky(a.id);
    await alice.write(w, [o]);
    await settle();
    rooms.clear();
    await alice.write(w, [{...o, 'parent-id': b.id}]);
    const heard = await rooms.next(m => m.type === 'items' && m.items.some(i => i['item-id'] === o['item-id']));
    assert.ok(!heard['board-id'], 'with everything else, not only in its new board\'s room');
    assert.deepEqual(heard.moved, [o['item-id']]);
  });

  await step('the board\'s presence comes in its room', async () => {
    rooms.clear();
    whole.send({type: 'presence', 'board-id': b.id, state: {name: 'Alice', pos: {x: 1, y: 1}}});
    rooms.send({type: 'presence', 'board-id': b.id, state: {name: 'Bob', pos: {x: 2, y: 2}, view: {x: 0, y: 0, width: 100, height: 100}}});
    const p = await rooms.next(m => m.type === 'presences' && m.presences.some(e => e.state?.name === 'Alice'));
    assert.equal(p['board-id'], b.id);
  });

  await step('a socket that didn\'t connect with rooms can\'t open any', async () => {
    whole.clear();
    whole.send({type: 'rooms', 'board-ids': [a.id]});
    assert.equal((await whole.next(m => m.type === 'error')).message.includes('rooms'), true);
  });

  whole.ws.close();
  rooms.ws.close();
});
