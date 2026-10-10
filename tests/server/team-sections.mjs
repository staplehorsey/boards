// Team sections: each team has a section in the item tree, an icon and a color;
// a private team's section and what is in it is seen and written only by its
// members (team.*, items.sync, items.get, the live socket).
//
//   BOARDS_URL=http://localhost:8697 node tests/server/team-sections.mjs
import WebSocket from 'ws';
import {assert, boardWrite, join, rejects, run, step, transit, user, uuid, BASE} from './lib-api.mjs';

let W;
const sync = (me, w, since = 0) => me.call('items.sync', {'workspace-id': w, since});
const ids = r => r.items.map(i => i['item-id']);
const idOf = async me => (await me.call('workspace.list-members', {'workspace-id': W})).find(m => m.email === me.email)['user-id'];

await run('team sections', async () => {
  const alice = user('TsAlice'), bob = user('TsBob'), carol = user('TsCarol');
  const w = await alice.workspace();
  W = w;
  await join(alice, w, bob, 'member');
  await join(alice, w, carol, 'member');
  let open, secret, secretSection, board;

  await step('a team gets a section named after it, with an icon and a color', async () => {
    const made = await alice.call('team.create', {'workspace-id': w, name: 'Design', icon: 'palette', color: 'blue'});
    open = made['team-id'];
    assert.ok(made['section-id']);
    const section = (await sync(bob, w)).items.find(i => i['item-id'] === made['section-id']);
    assert.equal(section['item-type'], 'section');
    assert.equal(section['parent-id'], w);
    assert.deepEqual(JSON.parse(section.data), {name: 'Design', 'team-id': open});
    const teams = await bob.call('team.get-workspace-teams', {'workspace-id': w});
    const t = teams.find(x => x['team-id'] === open);
    assert.equal(t.icon, 'palette');
    assert.equal(t.color, 'blue');
    assert.equal(t['private?'], false);
    assert.equal(t['member?'], false);
    assert.equal(t['section-id'], made['section-id']);
  });

  await step('renaming and restyling a team follows into its section', async () => {
    await alice.call('team.update', {'team-id': open, name: 'Product design', icon: 'brush'});
    const teams = await alice.call('team.get-workspace-teams', {'workspace-id': w});
    const t = teams.find(x => x['team-id'] === open);
    assert.equal(t.name, 'Product design');
    assert.equal(t.icon, 'brush');
    assert.equal(t.color, 'blue');
    const section = (await sync(bob, w)).items.filter(i => i['item-id'] === t['section-id']).pop();
    assert.equal(JSON.parse(section.data).name, 'Product design');
    assert.equal(section.title, 'Product design');
  });

  await step('a private team is seen only by its members', async () => {
    const made = await alice.call('team.create', {'workspace-id': w, name: 'Secret', private: true, 'private?': true});
    secret = made['team-id'];
    secretSection = made['section-id'];
    const b = boardWrite({parent: secretSection, title: 'Plans'});
    board = b.id;
    await alice.write(w, [b.item]);
    assert.ok(ids(await sync(alice, w)).includes(board));
    // Bob is not in it: neither the section nor its boards come to him.
    const bobs = ids(await sync(bob, w));
    assert.ok(!bobs.includes(secretSection));
    assert.ok(!bobs.includes(board));
    assert.ok(bobs.length > 2);
    assert.ok(!(await bob.call('team.get-workspace-teams', {'workspace-id': w})).some(t => t['team-id'] === secret));
    assert.ok((await alice.call('team.get-workspace-teams', {'workspace-id': w})).find(t => t['team-id'] === secret)['private?']);
  });

  await step('nor can a non-member read or write into it', async () => {
    await rejects(bob.call('items.get', {'item-id': board}), 403);
    await rejects(bob.call('items.list', {'parent-id': secretSection}), 403);
    await rejects(bob.call('team.get-team', {'team-id': secret}), 403);
    const intruder = boardWrite({parent: secretSection, title: 'Intruder'});
    await rejects(bob.write(w, [intruder.item]), 403);
    await rejects(bob.write(w, [{...boardWrite({id: board}).item, 'parent-id': secretSection, title: 'Renamed'}]), 403);
  });

  await step('joining makes the section and its boards appear', async () => {
    await alice.call('team.add-members', {'team-id': secret, 'user-ids': [await idOf(bob)]});
    assert.ok(ids(await sync(bob, w)).includes(board));
    assert.ok(ids(await sync(bob, w)).includes(secretSection));
    assert.equal((await bob.call('items.get', {'item-id': board}))['item-id'], board);
    const mine = boardWrite({parent: secretSection, title: 'Bob\'s'});
    await bob.write(w, [mine.item]);
    assert.ok(ids(await sync(alice, w)).includes(mine.id));
    assert.ok(!ids(await sync(carol, w)).includes(mine.id));
  });

  await step('a team made open shows to everyone, one made private hides again', async () => {
    await alice.call('team.update', {'team-id': secret, 'private?': false});
    assert.ok(ids(await sync(carol, w)).includes(board));
    await alice.call('team.update', {'team-id': secret, 'private?': true});
    assert.ok(!ids(await sync(carol, w)).includes(board));
    await rejects(carol.call('items.get', {'item-id': board}), 403);
  });

  await step('leaving a private team takes its boards away', async () => {
    const bobId = await idOf(bob);
    await bob.call('team.remove-member', {'team-id': secret, 'user-id': bobId});
    assert.ok(!ids(await sync(bob, w)).includes(board));
    await rejects(bob.call('items.get', {'item-id': board}), 403);
  });

  await step('MCP, the agent, export, task export, favorites and notifications show a non-member nothing of it', async () => {
    const aliceId = await idOf(alice), bobId = await idOf(bob);
    const mcp = async (me, name, args) => {
      const res = await fetch(`${BASE}/mcp`, {method: 'POST',
        headers: {'content-type': 'application/json', 'x-dev-user': me.email},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
      return (await res.json()).result;
    };
    // Alice (a member) sees the board through MCP; Bob (not in the team) does not.
    const listed = r => (r.structuredContent?.items ?? r.structuredContent?.results ?? []).map(i => i.id);
    assert.ok(listed(await mcp(alice, 'list_items', {workspace_id: w})).includes(board));
    assert.ok(!listed(await mcp(bob, 'list_items', {workspace_id: w})).includes(board));
    assert.ok(!listed(await mcp(bob, 'list_items', {workspace_id: w, parent_id: secretSection})).length);
    assert.ok(!listed(await mcp(bob, 'search', {workspace_id: w, query: 'Plans'})).includes(board));
    assert.ok(listed(await mcp(alice, 'search', {workspace_id: w, query: 'Plans'})).includes(board));
    for (const [name, args] of [['get_board', {board_id: board}],
                                ['add_objects', {board_id: board, objects: [{type: 'sticky', text: 'x', x: 0, y: 0}]}],
                                ['add_comment', {board_id: board, text: 'hi'}],
                                ['create_board', {workspace_id: w, title: 'Sneaky', parent_id: secretSection}]]) {
      const r = await mcp(bob, name, args);
      assert.ok(r.isError, `${name} should fail for a non-member`);
    }
    assert.ok(!(await mcp(alice, 'get_board', {board_id: board})).isError);
    // Exporting the workspace leaves it out.
    const count = async me => (await mcp(me, 'export', {workspace_id: w})).structuredContent.items;
    assert.ok(await count(alice) > await count(bob));
    // Task export of the board.
    assert.equal((await bob.get(`/api/task-export.fetch?workspace-id=${w}&project-id=${board}`)).status, 403);
    assert.equal((await alice.get(`/api/task-export.fetch?workspace-id=${w}&project-id=${board}`)).status, 200);
    // A comment mentioning Bob there tells nobody who can't see it.
    const u = id => `~u${id}`;
    const comment = {'item-id': uuid(), 'parent-id': board, 'item-type': 'comment', title: '',
      data: transit({content: [[':p', 'Hi ', [':ref', {'user-id': u(bobId)}, '@Bob']]], 'user-id': u(aliceId), 'attached-to-id': u(board)})};
    await alice.write(w, [comment]);
    const inbox = await bob.call('notifications.list', {'workspace-id': w});
    assert.ok(!JSON.stringify(inbox).includes(board));
    // Its mention suggestions are its members only, and no team.
    const sugg = await alice.call('items.list-mention-suggestions', {'item-id': board, 'search-text': ''});
    assert.ok(sugg.suggestions.every(s => s.kind === 'user' && s['user-id'] === aliceId), JSON.stringify(sugg));
    await rejects(bob.call('items.list-mention-suggestions', {'item-id': board, 'search-text': ''}), 403);
    // A favorite from before he left is no longer listed, and he can't add it.
    await rejects(bob.call('favorites.add', {'workspace-id': w, 'item-id': board}), 403);
    await alice.call('favorites.add', {'workspace-id': w, 'item-id': board});
    assert.ok((await alice.call('favorites.list', {'workspace-id': w})).items.some(i => i['item-id'] === board));
  });

  await step('anyone in the workspace may join an open team, not a private one', async () => {
    const before = (await carol.call('team.get-workspace-teams', {'workspace-id': w})).find(t => t['team-id'] === open);
    assert.equal(before['member?'], false);
    assert.equal(before['admin?'], false);
    await carol.call('team.join', {'team-id': open});
    const after = (await carol.call('team.get-workspace-teams', {'workspace-id': w})).find(t => t['team-id'] === open);
    assert.equal(after['member?'], true);
    assert.equal(after['member-count'], 2);
    assert.equal(after['admin?'], false);
    await rejects(carol.call('team.join', {'team-id': secret}), 403);
    // Only an admin changes a team.
    await rejects(carol.call('team.update', {'team-id': open, name: 'Mine'}), 403);
    assert.equal((await alice.call('team.get-team', {'team-id': open}))['admin?'], true);
  });

  await step('the live socket does not carry a private team\'s items either', async () => {
    const heard = [];
    const connect = me => new Promise((resolve, reject) => {
      const ws = new WebSocket(`${BASE.replace(/^http/, 'ws')}/api/events.sub?workspace-id=${w}`, {headers: {'x-dev-user': me.email}});
      ws.on('message', d => {
        const m = JSON.parse(d);
        if (m.type === 'items') heard.push([me.name, ...m.items.map(i => i['item-id'])]);
        if (m.type === 'hello') resolve(ws);
      });
      ws.on('error', reject);
    });
    const sockets = [await connect(alice), await connect(carol)];
    const live = boardWrite({parent: secretSection, title: 'Live'});
    await alice.write(w, [live.item]);
    await new Promise(r => setTimeout(r, 500));
    sockets.forEach(s => s.close());
    assert.ok(heard.some(h => h[0] === alice.name && h.includes(live.id)));
    assert.ok(!heard.some(h => h[0] === carol.name && h.includes(live.id)));
  });

  await step('deleting a team deletes its section and everything in it', async () => {
    await alice.call('team.delete', {'team-id': secret});
    const after = (await sync(alice, w)).items.filter(i => i['item-id'] === board || i['item-id'] === secretSection);
    assert.ok(after.length >= 2 && after.every(i => i.deleted));
    assert.ok(!(await alice.call('team.get-workspace-teams', {'workspace-id': w})).some(t => t['team-id'] === secret));
  });
});
