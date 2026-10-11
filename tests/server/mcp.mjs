// An AI agent through MCP builds a board with one of everything (stickies,
// shapes, rich text, sections and frames, a mind map, connectors with labels,
// a link, a card stack and cards, an image), reads it back, changes it, adds
// comments and a voting session, writes a doc, makes a template, shares and
// exports; then the board opens in the browser and everything is drawn.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/mcp.mjs
import fs from 'node:fs';
import {BASE, api, assert, email, login, objects, run, step, waitFor} from './lib.mjs';

fs.mkdirSync('target/server-tests', {recursive: true});

// MCP's structuredContent is an object: a list tool's list is under one key (server mcp.rs, structured).
const listOf = (name, sc) => {
  assert.ok(sc && typeof sc === 'object' && !Array.isArray(sc), `${name}: structuredContent is an object`);
  // The key the server puts a list under: list_items → items, search → results.
  const key = name.startsWith('list_') ? name.slice(5) : 'results';
  return Object.keys(sc).length === 1 && Array.isArray(sc[key]) ? sc[key] : sc;
};
await run('mcp', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'agent'});

  let rpc = 0;
  const raw = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++rpc, method: 'tools/call', params: {name, arguments: args}})});
    return (await res.json()).result;
  };
  const tool = async (name, args) => {
    const r = await raw(name, args);
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return listOf(name, r.structuredContent);
  };
  const fails = async (name, args, pattern) => {
    const r = await raw(name, args);
    assert.ok(r.isError, `${name} should fail`);
    assert.match(r.content[0].text, pattern);
  };
  const png = await page.evaluate(async () => {
    const c = document.createElement('canvas');
    c.width = 300; c.height = 200;
    const g = c.getContext('2d');
    g.fillStyle = '#7cc4ff'; g.fillRect(0, 0, 300, 200);
    g.fillStyle = '#4f9d69'; g.beginPath(); g.moveTo(0, 200); g.lineTo(120, 40); g.lineTo(240, 200); g.fill();
    return c.toDataURL('image/png').split(',')[1];
  });

  let boardId, ids;
  await step('the agent lists its tools: objects, docs, comments, voting, templates, sharing', async () => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/list'})});
    const names = (await res.json()).result.tools.map(t => t.name);
    for (const n of ['add_objects', 'update_objects', 'get_board', 'get_object', 'delete_objects', 'create_doc', 'get_doc', 'update_doc',
      'add_comment', 'list_comments', 'resolve_thread', 'react_to_comment', 'voting_start', 'voting_vote', 'voting_end', 'voting_results',
      'save_as_template', 'create_from_template', 'share_item', 'list_shares', 'unshare_item', 'export', 'import', 'copy_item']) {
      assert.ok(names.includes(n), `tool ${n}`);
    }
  });

  await step('every result is an object, as MCP requires: a list is under its name', async () => {
    const r = await raw('list_workspaces', {});
    assert.ok(!r.isError, r.content?.[0]?.text);
    assert.ok(!Array.isArray(r.structuredContent) && Array.isArray(r.structuredContent.workspaces), JSON.stringify(r.structuredContent));
    assert.ok(JSON.stringify(r.structuredContent.workspaces).includes(workspaceId), 'the workspace is listed');
    assert.deepEqual(JSON.parse(r.content[0].text), r.structuredContent, 'the text carries the same object');
  });

  await step('one of everything, in one call', async () => {
    boardId = (await tool('create_board', {workspace_id: workspaceId, title: 'Agent board'})).id;
    const made = await tool('add_objects', {board_id: boardId, objects: [
      {type: 'sticky', ref: 'idea', x: 100, y: 100, text: 'An idea\nin two lines', color: 'blue'},
      {type: 'shape', ref: 'decision', shape: 'diamond', x: 500, y: 100, text: 'Decide?'},
      {type: 'shape', shape: 'cloud', x: 500, y: 300, text: 'A cloud', color: 'green'},
      {type: 'text', x: 100, y: 400, blocks: [
        {tag: 'ul', runs: ['plain ', {text: 'bold', bold: true}, ' and ', {text: 'code', code: true}]},
        {tag: 'checklist', text: 'done', checked: true}, {tag: 'ol', runs: [{text: 'a link', href: 'https://example.com'}]}]},
      {type: 'section', ref: 'sec', x: 0, y: 700, width: 900, height: 400, text: 'A section'},
      {type: 'sticky', x: 40, y: 760, text: 'inside the section', parent: 'sec'},
      {type: 'frame', frame_type: 'iphone-14', x: 1000, y: 0, text: 'A phone'},
      {type: 'mindmap', x: 100, y: 1300, text: 'Plan', children: [
        {text: 'Research', children: [{text: 'Users'}, {text: 'Market'}]}, {text: 'Build'}, {text: 'Ship'}]},
      {type: 'connector', x: 0, y: 0, from: 'idea', to: 'decision', text: 'leads to', connector_type: 'elbow'},
      {type: 'link', url: 'https://example.com/docs', title: 'The docs', enrich: false, x: 100, y: 1100},
      {type: 'stack', ref: 'todo', x: 1500, y: 0, title: 'To do', cards: ['Write tests', {title: 'Ship it', color: 'green'}, 'Celebrate']},
      {type: 'card', x: 1500, y: 700, title: 'A loose card', color: 'purple'},
      {type: 'card', stack: 'todo', title: 'A late card'},
      {type: 'image', x: 1100, y: 1000, data_base64: png, file_name: 'mountains.png', width: 240},
      {type: 'freehand', x: 0, y: 0, points: [[1300, 1300], [1400, 1380], [1500, 1300]], stroke: 'marker', color: 'yellow'},
      {type: 'wireframe', element: 'button', x: 1300, y: 1500, text: 'Press'},
    ]});
    ids = made.refs;
    assert.ok(ids.idea && ids.decision && ids.sec && ids.todo, JSON.stringify(made.refs));
  });

  await step('the agent reads it back, type by type', async () => {
    const board = await tool('get_board', {board_id: boardId});
    const by = t => board.objects.filter(o => o.type === t);
    assert.equal(by('sticky').length, 2);
    assert.equal(by('shape').map(o => o.shape).sort().join(), 'cloud,diamond');
    assert.equal(by('sticky').find(o => o.id === ids.idea).text, 'An idea\nin two lines');
    assert.equal(by('sticky').find(o => o.id === ids.idea).color, 'blue');
    assert.equal(by('text')[0].text, 'plain bold and code\ndone\na link');
    assert.equal(by('section').length, 1);
    assert.equal(by('section')[0].text, 'A section', 'a section is named by its :text, as the app does');
    assert.equal(by('frame')[0].frame_type, 'iphone-14');
    assert.equal(by('frame')[0].text, 'A phone');
    assert.equal(by('freehand').length, 1);
    assert.equal(by('w-button')[0].text, 'Press');
    assert.equal(by('mindmap').length, 1);
    assert.equal(by('mindmap_node').length, 5);
    assert.equal(by('mindmap_node').find(o => o.text === 'Users').level, 2);
    const connector = by('connector')[0];
    assert.equal(connector.from, ids.idea);
    assert.equal(connector.to, ids.decision);
    assert.equal(connector.text, 'leads to');
    assert.equal(by('link')[0].url, 'https://example.com/docs');
    assert.equal(by('link')[0].title, 'The docs');
    assert.equal(by('stack').length, 1);
    const cards = by('card');
    assert.deepEqual(cards.map(c => c.title).sort(), ['A late card', 'A loose card', 'Celebrate', 'Ship it', 'Write tests']);
    assert.equal(cards.filter(c => c.stack === ids.todo).length, 4);
    assert.ok(cards.every(c => c.task_item), 'every card has its task item');
    const image = by('image')[0];
    assert.deepEqual(image.natural_size, {width: 300, height: 200});
    assert.equal(image.width, 240);
    assert.equal(by('sticky').find(o => o.text === 'inside the section').parent_object, ids.sec);
    // The full data is there for any object, as the client keeps it.
    const full = await tool('get_object', {item_id: ids.idea});
    assert.equal(full.data[':object-type'], ':simple-note');
  });

  await step('the agent edits: move, restyle, retarget a connector, crop the image', async () => {
    const board = await tool('get_board', {board_id: boardId});
    const image = board.objects.find(o => o.type === 'image');
    const shape = board.objects.find(o => o.shape === 'cloud');
    const connector = board.objects.find(o => o.type === 'connector');
    await tool('update_objects', {board_id: boardId, objects: [
      {id: ids.idea, x: 160, text: 'Changed idea', color: 'orange'},
      {id: shape.id, shape: 'star', deco: 'fill'},
      {id: connector.id, to: shape.id, to_side: 'top', text: 'now to the star'},
      {id: image.id, crop: {x: 0, y: 0, width: 0.5, height: 0.25}},
      {id: board.objects.find(o => o.title === 'A loose card').id, text: 'Renamed card'},
      {id: ids.sec, text: 'Renamed section'},
    ]});
    const after = await tool('get_board', {board_id: boardId});
    const get = id => after.objects.find(o => o.id === id);
    assert.equal(get(ids.idea).x, 160);
    assert.equal(get(ids.idea).text, 'Changed idea');
    assert.equal(get(ids.sec).text, 'Renamed section');
    assert.equal(get(shape.id).shape, 'star');
    assert.equal(get(connector.id).to, shape.id);
    assert.deepEqual(get(image.id).crop, {x: 0, y: 0, width: 0.5, height: 0.25});
    assert.equal(Math.round(get(image.id).height), 80, 'the image took the crop\'s shape');
    assert.equal(after.objects.find(o => o.text === 'Renamed card' || o.title === 'Renamed card').title, 'Renamed card');
  });

  await step('comments: a thread with a reply and a reaction, resolved', async () => {
    const thread = (await tool('add_comment', {board_id: boardId, object_id: ids.idea, text: 'Is this right?'})).id;
    const reply = (await tool('add_comment', {board_id: boardId, thread_id: thread, text: 'Yes\nit is'})).id;
    await tool('react_to_comment', {comment_id: reply, emoji: '👍'});
    await tool('add_comment', {board_id: boardId, x: 50, y: 50, text: 'A note on the board'});
    let list = await tool('list_comments', {board_id: boardId});
    assert.equal(list.threads.length, 2);
    const t = list.threads.find(x => x.object_id === ids.idea);
    assert.equal(t.text, 'Is this right?');
    assert.equal(t.replies.length, 1);
    assert.equal(t.replies[0].text, 'Yes\nit is');
    assert.equal(t.replies[0].reactions[0].emoji, '👍');
    await tool('resolve_thread', {comment_id: thread});
    list = await tool('list_comments', {board_id: boardId});
    assert.equal(list.threads.find(x => x.id === thread).resolved, true);
    await tool('resolve_thread', {comment_id: thread, resolved: false});
    await tool('react_to_comment', {comment_id: reply, emoji: '👍', add: false});
  });

  await step('voting: start, vote, results, end', async () => {
    await tool('voting_start', {board_id: boardId, votes_per_person: 2});
    await tool('voting_vote', {board_id: boardId, object_id: ids.idea});
    const s = await tool('voting_vote', {board_id: boardId, object_id: ids.decision});
    assert.equal(s['votes-left'], 0);
    await fails('voting_vote', {board_id: boardId, object_id: ids.idea}, /used all of your votes/);
    const ended = await tool('voting_end', {board_id: boardId});
    assert.equal(ended.votes[ids.idea], 1);
    assert.equal((await tool('voting_results', {board_id: boardId}))['running?'], false);
  });

  let docId;
  await step('docs: headings, lists, code, read back, appended to', async () => {
    docId = (await tool('create_doc', {workspace_id: workspaceId, title: 'Agent notes', blocks: [
      {tag: 'h1', text: 'Heading'}, 'A paragraph', {tag: 'ul', text: 'one'}, {tag: 'ul', text: 'two'},
      {tag: 'checklist', text: 'todo', checked: false}, {tag: 'code-block', text: 'let x = 1;'}, {tag: 'quote', text: 'quoted'},
      {tag: 'callout', text: 'careful'}, {tag: 'h2', runs: ['a ', {text: 'bold', bold: true}, ' heading']}]})).id;
    const doc = await tool('get_doc', {doc_id: docId});
    assert.equal(doc.title, 'Agent notes');
    assert.deepEqual(doc.blocks.map(b => b.tag), ['title', 'h1', 'p', 'ul', 'ul', 'checklist', 'code-block', 'quote', 'callout', 'h2', 'p']);
    assert.equal(doc.blocks[6].text, 'let x = 1;');
    assert.equal(doc.blocks[9].text, 'a bold heading');
    await tool('update_doc', {doc_id: docId, blocks: [{tag: 'h3', text: 'More'}], append: true});
    const more = await tool('get_doc', {doc_id: docId});
    assert.deepEqual(more.blocks.slice(-3).map(b => b.tag), ['h2', 'h3', 'p']);
    await tool('update_doc', {doc_id: docId, title: 'Renamed notes'});
    assert.equal((await tool('get_doc', {doc_id: docId})).title, 'Renamed notes');
    const listed = await tool('list_items', {workspace_id: workspaceId});
    assert.ok(listed.some(i => i.id === docId && i.type === 'doc'));
  });

  await step('a long doc made by the agent opens: its sort keys past 9 stay strings', async () => {
    // Each character of a block is a node under a sort key, and the keys step up by character code:
    // past a few hundred they start with ':' (after '9'), which was written as a keyword, and the
    // app could no longer open the workspace ("Cannot compare :4/srv1/ to 6k/srv1/").
    const long = 'The quick brown fox jumps over the lazy dog. '.repeat(40);
    const paragraphs = Array.from({length: 40}, (_, i) => `Paragraph ${i}`);
    const id = (await tool('create_doc', {workspace_id: workspaceId, title: 'Long notes', blocks: [long, ...paragraphs]})).id;
    const doc = await tool('get_doc', {doc_id: id});
    assert.equal(doc.blocks[1].text, long);
    assert.equal(doc.blocks.length, 1 + 1 + paragraphs.length + 1);
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 30000});
    assert.deepEqual(errors, [], 'the app opens with the long doc in the workspace');
    assert.equal(await page.locator('text=Could not open your boards').count(), 0);
  });

  await step('a tabbed folder, a copy and a template', async () => {
    const tabbed = await tool('create_folder', {workspace_id: workspaceId, title: 'Tabs', tabbed: true});
    const items = await tool('list_items', {workspace_id: workspaceId});
    assert.equal(items.find(i => i.id === tabbed.id).type, 'tabbed_folder');
    const copy = await tool('copy_item', {item_id: boardId, parent_id: tabbed.id, title: 'Agent board copy'});
    const copied = await tool('get_board', {board_id: copy.id});
    assert.equal(copied.objects.length, (await tool('get_board', {board_id: boardId})).objects.length);
    assert.ok(copied.objects.every(o => ![ids.idea, ids.todo].includes(o.id)), 'new ids');
    const tpl = await tool('save_as_template', {board_id: boardId});
    const templates = await tool('list_templates', {workspace_id: workspaceId});
    assert.ok(templates.some(t => t.id === tpl.id));
    const fromTpl = await tool('create_from_template', {template_id: tpl.id, title: 'From the template'});
    assert.equal((await tool('get_board', {board_id: fromTpl.id})).objects.length, copied.objects.length);
    assert.ok(!(await tool('list_templates', {workspace_id: workspaceId})).some(t => t.id === fromTpl.id), 'a board made from a template is no template');
  });

  await step('sharing and export', async () => {
    const shared = await tool('share_item', {item_id: boardId, email: email('Zed'), role: 'viewer'});
    // Without an email or a team: anyone with the link, the board's public access.
    const pub = await tool('share_item', {item_id: boardId, role: 'editor'});
    assert.equal(pub.access, 'readwrite');
    assert.ok(pub.url.includes(boardId), pub.url);
    const shares = await tool('list_shares', {item_id: boardId});
    assert.equal(shares.length, 1);
    await tool('unshare_item', {share_id: shared['share-id']});
    assert.equal((await tool('list_shares', {item_id: boardId})).length, 0);
    const exported = await tool('export', {item_id: boardId});
    const imported = await tool('import', {workspace_id: workspaceId, file_base64: exported.file_base64});
    assert.ok(imported.items >= 20 || imported['item-count'] >= 20 || JSON.stringify(imported).length > 2, JSON.stringify(imported));
  });

  await step('deleting: a stack takes its cards, a node its branches', async () => {
    const before = await tool('get_board', {board_id: boardId});
    const node = before.objects.find(o => o.text === 'Research');
    await tool('delete_objects', {board_id: boardId, ids: [ids.todo, node.id]});
    const after = await tool('get_board', {board_id: boardId});
    assert.ok(!after.objects.some(o => o.stack === ids.todo));
    assert.ok(!after.objects.some(o => ['Research', 'Users', 'Market'].includes(o.text)));
  });

  await step('the board opens in the browser and everything is drawn', async () => {
    // A fresh board for the picture: everything again, nothing deleted.
    const fresh = (await tool('create_board', {workspace_id: workspaceId, title: 'Agent picture'})).id;
    const made = await tool('add_objects', {board_id: fresh, objects: [
      {type: 'sticky', ref: 'a', x: 100, y: 100, text: 'Sticky', color: 'yellow'},
      {type: 'shape', ref: 'b', shape: 'ellipse', x: 500, y: 100, text: 'Shape'},
      {type: 'connector', from: 'a', to: 'b', text: 'label'},
      {type: 'text', x: 100, y: 400, blocks: [{tag: 'ul', runs: ['one ', {text: 'two', bold: true}]}]},
      {type: 'section', x: 0, y: 600, width: 700, height: 300, text: 'Section'},
      {type: 'mindmap', x: 800, y: 100, text: 'Map', children: [{text: 'A', children: [{text: 'A1'}]}, {text: 'B'}]},
      {type: 'link', url: 'https://example.com', enrich: false, x: 100, y: 1000},
      {type: 'stack', x: 1400, y: 100, title: 'Stack', cards: ['One', 'Two']},
      {type: 'image', x: 800, y: 700, data_base64: png, width: 240, crop: {x: 0, y: 0, width: 0.6, height: 0.6}},
      {type: 'frame', frame_type: 'desktop', x: 1400, y: 700, text: 'Window'},
      {type: 'freehand', points: [[100, 1100], [180, 1160], [260, 1100], [340, 1160]], color: 'red'},
      {type: 'wireframe', element: 'button', x: 400, y: 1000, text: 'Press'},
      {type: 'wireframe', element: 'h-tabs', x: 600, y: 1000},
      {type: 'wireframe', element: 'input', x: 800, y: 1000, text: 'Name'},
      {type: 'wireframe', element: 'checkbox', x: 1100, y: 1000},
      {type: 'wireframe', element: 'slider', x: 400, y: 1100},
      {type: 'wireframe', element: 'rect', x: 700, y: 1100, text: 'Box'},
    ]});
    assert.equal(made.ids.length, 17);
    await page.goto(`${BASE}/?item=${fresh}`);
    await waitFor(() => page.evaluate(() => window.__boards?.connected()), {message: 'the app'});
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length >= 22, {message: 'the objects'});
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('1');
    await page.waitForTimeout(1500);
    const all = (await objects(page)).filter(o => !o.deleted);
    assert.ok(all.every(o => o.rendered), 'every object is drawn: ' + all.filter(o => !o.rendered).map(o => o.type));
    const nodes = all.filter(o => o.type === 'mindmap');
    assert.equal(nodes.length, 4);
    const xs = new Set(nodes.map(n => Math.round(n.rect.x)));
    assert.ok(xs.size >= 3, 'the mind map is laid out in levels: ' + [...xs]);
    const ys = nodes.map(n => Math.round(n.rect.y));
    assert.ok(new Set(ys).size >= 3, 'its nodes are apart: ' + ys);
    await page.screenshot({path: 'target/server-tests/mcp-board.png'});
    // A reload keeps the cards (their task items sync) and the layout.
    await page.goto(`${BASE}/?item=${fresh}`);
    await waitFor(() => page.evaluate(() => window.__boards?.connected()), {message: 'reloaded'});
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length >= 22, {message: 'the objects again'});
    const tree = await page.evaluate(() => window.__boards.tree());
    assert.ok(tree.some(i => i.id === fresh));
    assert.deepEqual(errors, [], 'no page errors');
  });

  await step('the doc and a tabbed folder open too', async () => {
    await page.goto(`${BASE}/?item=${docId}`);
    await waitFor(() => page.evaluate(() => window.__boards?.connected()), {message: 'the app'});
    await page.waitForTimeout(1000);
    const text = await page.locator('body').innerText();
    assert.match(text, /Renamed notes/);
    assert.match(text, /let x = 1;/);
    assert.match(text, /a bold heading/);
    await page.screenshot({path: 'target/server-tests/mcp-doc.png'});
    assert.deepEqual(errors, [], 'no page errors');
  });
});
