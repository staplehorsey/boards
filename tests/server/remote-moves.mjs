import {BASE, api, assert, login, objects, run, step, tool, waitFor} from './lib.mjs';
// Two people on one board: the other side's connector re-routes while a note is dragged, and a
// drag of over 100 notes (a fast move here) shows there note by note and is saved.
//
//   BOARDS_URL=http://localhost:8397 node tests/server/remote-moves.mjs
await run('remote moves', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: `bob@test.dev`});
  const bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: 'same'});
  for (const p of [alice.page, bob.page]) { p.on('pageerror', e => console.log('pageerror', e.message)); p.on('console', m => m.type() === 'error' && !/Failed to load/.test(m.text()) && console.log('console error', m.text().slice(0, 300))); }
  for (const p of [alice.page, bob.page]) await p.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'moves'});
  const mcp = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
    const body = await res.json();
    assert.ok(!body.result?.isError, JSON.stringify(body));
  };
  // The screen point of board point (bx, by) on `page`: the pointer moved until the board point
  // it is over (its presence) is that one.
  const screenOf = async (page, bx, by) => {
    let p = {x: bx, y: by + 48};
    for (let i = 0; i < 5; i++) {
      await page.mouse.move(p.x, p.y);
      const at = await waitFor(() => page.evaluate(([x, y]) => {
        const c = $CLJS.cljs.core, kw = (n, ns) => c.keyword(ns, n);
        const db = c.deref($CLJS.uni.flow.app_db);
        const pos = c.get_in(db, c.vector(kw('local', 'board.multiplayer.state'), c.get(db, kw('selected-item-id', 'items.state.select')), kw('pos')));
        return pos && [c.get(pos, kw('x')), c.get(pos, kw('y'))];
      }, [p.x, p.y]), {message: 'the pointer on the board'});
      if (Math.abs(at[0] - bx) < 1 && Math.abs(at[1] - by) < 1) break;
      p = {x: p.x + bx - at[0], y: p.y + by - at[1]};
    }
    return p;
  };
  const transient = (page, pick) => page.evaluate(([board, pick]) => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const db = c.deref($CLJS.uni.flow.app_db);
    const t = c.get_in(db, c.vector(kw('objects', 'board.object.state.transient'), c.uuid(board)));
    return c.into_array(c.map(o => c.pr_str(c.get_in(o, c.vector(kw('data'), kw(pick)))), c.vals(t)));
  }, [boardId, pick]);

  await step('a remote connector follows a dragged note', async () => {
    await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 100, y: 100, text: 'A'}, {type: 'sticky', x: 600, y: 300, text: 'B'}]});
    await waitFor(async () => (await objects(bob.page)).filter(o => !o.deleted).length === 2, {message: 'two notes'});
    // A connector from A to B through the app.
    const rects = (await objects(alice.page)).map(o => ({t: o.text, r: o.rect}));
    const a = rects.find(o => o.t === 'A').r, b = rects.find(o => o.t === 'B').r;
    await tool(alice.page, 'Connector');
    await alice.page.mouse.move(a.x + a.width, a.y + a.height / 2 + 48);
    await alice.page.mouse.down();
    await alice.page.mouse.move(b.x + 20, b.y + b.height / 2 + 48, {steps: 8});
    await alice.page.mouse.up();
    await waitFor(async () => (await objects(bob.page)).some(o => o.type === 'connector'), {message: 'the connector arrives'});
    await alice.page.keyboard.press('Escape');
    await alice.page.waitForTimeout(500);
    const before = await transient(bob.page, 'path');
    await alice.page.mouse.move(a.x + 60, a.y + 60 + 48);
    await alice.page.mouse.down();
    for (let i = 1; i <= 8; i++) await alice.page.mouse.move(a.x + 60, a.y + 60 + 48 + i * 25);
    await alice.page.waitForTimeout(800);
    const during = await transient(bob.page, 'path');
    console.log('connector before', before.filter(p => p !== 'nil').join('|').slice(0, 160));
    console.log('connector during', during.filter(p => p !== 'nil').join('|').slice(0, 160));
    assert.notEqual(before.join(), during.join(), 'the connector re-routes on the other side');
    await alice.page.mouse.up();
    await alice.page.waitForTimeout(1500);
    const after = await transient(bob.page, 'path');
    console.log('connector after', after.filter(p => p !== 'nil').join('|').slice(0, 160));
  });

  // A move that comes only with the items (here a keyboard nudge, which shares no move: the
  // original's C9e/a5c/B9e tell others only with :broadcast?, which a nudge doesn't pass):
  // the other side eases the object there rather than jumping. (Shared, the nudge's start and
  // its one step came some 20 ms apart and were played back within a frame or two.)
  await step('a remote nudge eases into place', async () => {
    await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 300, y: 450, text: 'Nudge'}]});
    const note = await waitFor(async () => (await objects(alice.page)).find(o => o.text === 'Nudge'), {message: 'the note'});
    await waitFor(async () => (await objects(bob.page)).some(o => o.id === note.id), {message: 'the note at Bob'});
    const {x, y, width, height} = note.rect;
    await alice.page.mouse.click(x + width / 2, y + height / 2 + 48);
    await bob.page.evaluate(([board, id]) => {
      const c = $CLJS.cljs.core, kw = (n, ns) => c.keyword(ns, n);
      window.__nudge = []; window.__nudgeMoves = 0;
      const frame = () => {
        const db = c.deref($CLJS.uni.flow.app_db);
        const o = c.get_in(db, c.vector(kw('objects', 'board.object.state.transient'), c.uuid(board), c.uuid(id)));
        const r = o && c.get_in(o, c.vector(kw('data'), kw('rect')));
        if (r) window.__nudge.push(c.get(r, kw('x')));
        if (c.seq(c.get(db, kw('moves', 'board.multiplayer.moves')))) window.__nudgeMoves++;
        if (window.__nudge.length < 1000) requestAnimationFrame(frame);
      };
      requestAnimationFrame(frame);
    }, [boardId, note.id]);
    await alice.page.keyboard.press('Shift+ArrowRight');
    const to = await waitFor(async () => { const r = (await objects(bob.page)).find(o => o.id === note.id).rect; return r.x > x && r.x; }, {message: 'the nudge at Bob'});
    await bob.page.waitForTimeout(500);
    const xs = await bob.page.evaluate(() => window.__nudge);
    const between = xs.filter(v => v > x + 0.5 && v < to - 0.5);
    console.log(`nudged ${x} → ${to}; Bob drew ${between.length} frames between`);
    assert.equal(await bob.page.evaluate(() => window.__nudgeMoves), 0, 'a nudge is not shared as a move');
    assert.ok(between.length >= 2, 'drawn on its way, not jumped');
    assert.equal(xs[xs.length - 1], to, 'and rests where it is saved');
  });

  // Beyond the original: a resize is shared as it goes (presence :resizing), and drawn every
  // frame at the other side; before, it showed as the resize's writes came (some ten a second).
  await step('a remote resize is drawn as it goes', async () => {
    const note = (await objects(alice.page)).find(o => o.text === 'Nudge');
    const {x, y, width, height} = note.rect;
    await bob.page.evaluate(([board, id]) => {
      const c = $CLJS.cljs.core, kw = (n, ns) => c.keyword(ns, n);
      window.__sizes = [];
      const frame = () => {
        const o = c.get_in(c.deref($CLJS.uni.flow.app_db), c.vector(kw('objects', 'board.object.state.transient'), c.uuid(board), c.uuid(id)));
        const r = o && c.get_in(o, c.vector(kw('data'), kw('rect')));
        if (r) window.__sizes.push(c.get(r, kw('width')));
        if (window.__sizes.length < 2000) requestAnimationFrame(frame);
      };
      requestAnimationFrame(frame);
    }, [boardId, note.id]);
    // The top right handle of the selected note, up and right (away from the window's edges,
    // where the view would pan).
    await alice.page.mouse.move(x + width, y + 48);
    await alice.page.mouse.down();
    for (let i = 1; i <= 40; i++) { await alice.page.mouse.move(x + width + i * 5, y + 48 - i * 3); await alice.page.waitForTimeout(25); }
    await alice.page.mouse.up();
    await waitFor(async () => (await objects(bob.page)).find(o => o.id === note.id).rect.width > width + 150, {message: 'the resize at Bob'});
    await bob.page.waitForTimeout(800);
    const to = (await objects(bob.page)).find(o => o.id === note.id).rect.width;
    const ws = await bob.page.evaluate(() => window.__sizes);
    const sizes = new Set(ws.filter(w => w > width && w < to));
    console.log(`resized ${width} → ${to}; Bob drew ${sizes.size} sizes between`);
    assert.ok(sizes.size >= 20, 'drawn at many sizes on its way, not at each write only');
    assert.equal(ws[ws.length - 1], to, 'and rests at the size saved');
  });

  // Beyond the original: a stroke shows as it is drawn (presence :stroke), and goes once saved.
  await step('a remote stroke shows as it is drawn', async () => {
    await bob.page.evaluate(() => {
      window.__stroke = [];
      const frame = () => {
        const p = document.querySelector('[data-wc="remote-strokes"] path');
        window.__stroke.push(p ? (p.getAttribute('d') || '').length : -1);
        if (window.__stroke.length < 3000) requestAnimationFrame(frame);
      };
      requestAnimationFrame(frame);
    });
    await alice.page.keyboard.press('Escape');
    await tool(alice.page, 'Freehand drawing');
    await alice.page.mouse.move(200, 700);
    await alice.page.mouse.down();
    for (let i = 1; i <= 40; i++) { await alice.page.mouse.move(200 + i * 10, 700 + 40 * Math.sin(i / 4)); await alice.page.waitForTimeout(25); }
    const during = await bob.page.evaluate(() => window.__stroke.slice());
    await alice.page.mouse.up();
    // (Escape leaves the freehand tool; the first one may only deselect.)
    await alice.page.keyboard.press('Escape');
    await alice.page.keyboard.press('Escape');
    await waitFor(async () => (await objects(bob.page)).some(o => o.type === 'freehand'), {message: 'the stroke saved at Bob'});
    await waitFor(() => bob.page.evaluate(() => !document.querySelector('[data-wc="remote-strokes"] path')), {message: 'the drawn stroke goes'});
    const lengths = new Set(during.filter(l => l > 0));
    console.log(`Bob drew the stroke growing through ${lengths.size} lengths before it was saved`);
    assert.ok(lengths.size >= 5, 'drawn as it grows');
  });

  // docs/REALTIME.md: others' moves are played back between their messages, and a dropped
  // object stays where it is drawn until the move's result comes (it went back to where it
  // started, then jumped to where it was dropped).
  await step('a remote drag glides between messages and lands without going back', async () => {
    await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 900, y: 100, text: 'Glide'}]});
    const id = await waitFor(async () => (await objects(bob.page)).find(o => o.text === 'Glide')?.id, {message: 'the note at Bob'});
    const {x, y, width, height} = (await objects(alice.page)).find(o => o.id === id).rect;
    // Bob draws the note every frame: where it is drawn (its render copy).
    await bob.page.evaluate(([board, id]) => {
      const c = $CLJS.cljs.core, kw = (n, ns) => c.keyword(ns, n);
      window.__glide = [];
      const frame = () => {
        const o = c.get_in(c.deref($CLJS.uni.flow.app_db), c.vector(kw('objects', 'board.object.state.transient'), c.uuid(board), c.uuid(id)));
        const r = o && c.get_in(o, c.vector(kw('data'), kw('rect')));
        if (r) window.__glide.push([performance.now(), c.get(r, kw('x'))]);
        if (window.__glide.length < 2000) requestAnimationFrame(frame);
      };
      requestAnimationFrame(frame);
    }, [boardId, id]);
    // The middle of the note on Alice's screen (her view may have moved). The drag goes 300 px
    // right, or left when that would end in the band by the window's edge where the view pans
    // (auto-pan): the note then runs on, ever faster, which is not the glide this is about.
    const at = await screenOf(alice.page, x + width / 2, y + height / 2);
    const dir = at.x + 300 < (alice.page.viewportSize().width - 100) ? 1 : -1;
    await alice.page.mouse.move(at.x, at.y);
    await alice.page.mouse.down();
    for (let i = 1; i <= 30; i++) { await alice.page.mouse.move(at.x + dir * i * 10, at.y); await alice.page.waitForTimeout(16); }
    await alice.page.mouse.up();
    await waitFor(async () => dir * ((await objects(bob.page)).find(o => o.id === id).rect.x - x) > 250, {message: 'the move saved at Bob'});
    await bob.page.waitForTimeout(800);
    const xs = await bob.page.evaluate(() => window.__glide.map(([, x]) => x));
    const moved = xs.filter((v, i) => i && v !== xs[i - 1]).length;
    // (A prediction past a late message may give back a little; going back to the start, ~300 px, is what this is about.)
    const backs = xs.filter((v, i) => i && dir * (v - xs[i - 1]) < -20).length;
    console.log(`Bob drew the note at ${moved} places; went back ${backs} times; ended at ${xs[xs.length - 1]} (from ${x}, ${dir > 0 ? 'right' : 'left'})`);
    assert.ok(moved >= 15, 'drawn moving on many frames, not at each message only');
    assert.equal(backs, 0, 'never back towards where it started');
    assert.equal(Math.round(xs[xs.length - 1]), Math.round((await objects(bob.page)).find(o => o.id === id).rect.x), 'it rests where it is saved');
  });

  await step('a remote move of over 100 objects', async () => {
    const objs = [];
    for (let i = 0; i < 105; i++) objs.push({type: 'sticky', x: 1500 + (i % 15) * 130, y: 1500 + Math.floor(i / 15) * 130, text: `n${i}`});
    await mcp('add_objects', {board_id: boardId, objects: objs});
    await waitFor(async () => (await objects(bob.page)).filter(o => !o.deleted).length >= 107, {timeout: 30000, message: 'the notes arrive'});
    await alice.page.keyboard.press('1');
    await alice.page.waitForTimeout(1000);
    await alice.page.mouse.move(100, 80);
    await alice.page.mouse.down();
    await alice.page.mouse.move(1420, 930, {steps: 10});
    await alice.page.mouse.up();
    await alice.page.waitForTimeout(800);
    await alice.page.waitForTimeout(3000);
    const rectOf = async (page, text) => (await objects(page)).find(o => o.text === text).rect;
    const trectOf = async (page, text) => (await transient(page, 'rect')).filter(r => r !== 'nil');
    const start = await rectOf(bob.page, 'n0');
    const rectsBefore = new Set(await transient(bob.page, 'rect'));
    await alice.page.mouse.move(540, 282);
    await alice.page.waitForTimeout(400);
    await alice.page.mouse.move(542, 284);
    await alice.page.waitForTimeout(400);
    await alice.page.mouse.down();
    const t0 = Date.now();
    for (let i = 1; i <= 10; i++) await alice.page.mouse.move(540 + i * 10, 282 + i * 6);
    await alice.page.waitForTimeout(800);
    console.log('drag took', Date.now() - t0, 'ms');
    const fast = await alice.page.evaluate(() => { const c = $CLJS.cljs.core; const m = c.get(c.deref($CLJS.uni.flow.app_db), c.keyword('board.object.state.moving', 'fast-move')); return m ? c.pr_str(c.get(m, c.keyword('fast?'))) : 'none'; });
    console.log('Alice fast?', fast);
    const during = (await transient(bob.page, 'rect')).filter(r => !rectsBefore.has(r));
    console.log('Bob sees', during.length, 'notes moved during the drag');
    assert.ok(during.length >= 100, 'the other side follows the move');
    await alice.page.mouse.up();
    await alice.page.waitForTimeout(3000);
    const end = await rectOf(bob.page, 'n0');
    console.log('n0 before', JSON.stringify(start), 'after', JSON.stringify(end));
    assert.ok(end.x > start.x + 50, 'saved on the other side');
  });
});
