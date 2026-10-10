// What MCP writes is what the app writes. Each kind of object is made twice:
// by hand in the browser (with the toolbar, as a person would), and through
// MCP with the same input; the saved data of the two must have the same
// keys and the same kinds of values (tests/server/shape.mjs says what is
// left out of the comparison).
//
//   BOARDS_URL=http://localhost:8297 node tests/server/mcp-shapes.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';
import {drag, drawWith, tool} from '../../parity/lib/ui.mjs';
import {shapeDiff} from './shape.mjs';

// MCP's structuredContent is an object: a list tool's list is under one key (server mcp.rs, structured).
const listOf = (name, sc) => {
  assert.ok(sc && typeof sc === 'object' && !Array.isArray(sc), `${name}: structuredContent is an object`);
  // The key the server puts a list under: list_items → items, search → results.
  const key = name.startsWith('list_') ? name.slice(5) : 'results';
  return Object.keys(sc).length === 1 && Array.isArray(sc[key]) ? sc[key] : sc;
};
await run('mcp shapes', async browser => {
  // One signed-in person, a token for MCP, and helpers, per group of objects
  // (each group gets a fresh board, so objects don't land on each other).
  async function session(name) {
    const {page} = await login(browser, name);
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const {token} = await api(page, 'account.create-api-token', {name: 'shapes'});
    const call = async (tool_, args) => {
      const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name: tool_, arguments: args}})});
      const r = (await res.json()).result;
      assert.ok(!r.isError, `${tool_}: ${r.content?.[0]?.text}`);
      return listOf(tool_, r.structuredContent);
    };
    const settle = () => page.waitForTimeout(500);
    const count = async () => (await objects(page)).filter(o => !o.deleted).length;
    // Does `fn` add an object? (It may add more, like a stack and its card.)
    const adds = async (label, fn, n = 1) => {
      const before = await count();
      await fn();
      await waitFor(async () => (await count()) >= before + n, {message: `${label} to be made`, timeout: 8000});
      await page.keyboard.press('Escape'); await page.keyboard.press('Escape');
      await settle();
    };
    const click = async (x, y) => { await page.mouse.move(x, y); await settle(); await page.mouse.click(x, y); await settle(); };
    const boardId = () => page.evaluate(() => window.__boards.tree().find(i => i.type === 'file').id);
    const saved = async () => (await call('get_board', {board_id: await boardId(), details: true})).objects;
    const workspace = await page.evaluate(() => window.__boards.workspaceId());
    // The same objects through MCP, in a board of their own.
    const viaMcp = async specs => {
      const b = (await call('create_board', {workspace_id: workspace, title: 'MCP'})).id;
      await call('add_objects', {board_id: b, objects: specs});
      return (await call('get_board', {board_id: b, details: true})).objects;
    };
    return {page, call, settle, adds, click, saved, viaMcp};
  }
  // Pairs the app's objects with MCP's, in the order they were made.
  const compare = (app, mcp, label) => {
    assert.equal(mcp.length, app.length, `${label}: MCP made ${mcp.map(o => o.data[':object-type'])}, the app ${app.map(o => o.data[':object-type'])}`);
    const problems = [];
    app.forEach((o, i) => {
      assert.equal(mcp[i].data[':object-type'], o.data[':object-type'], `${label} #${i}: the kind of object`);
      for (const p of shapeDiff(o.data, mcp[i].data)) problems.push(`${o.data[':object-type']}: ${p}`);
    });
    assert.ok(!problems.length, `${label}: MCP's data differs from the app's:\n  ${problems.join('\n  ')}`);
  };

  await step('sticky, shape, text, section, mind map with a branch and a connector', async () => {
    const s = await session('Alice');
    const {page} = s;
    await s.adds('a sticky', async () => { await tool(page, 'Sticky note'); await s.click(300, 200); await page.keyboard.type('Hello sticky'); await page.keyboard.press('Escape'); });
    await s.adds('a shape', async () => {
      await drawWith(page, s.settle, 'Diagram shapes', [600, 200], [760, 300]);
      await s.click(680, 250); await page.keyboard.press('Enter'); await s.settle(); await page.keyboard.type('Shape text'); await page.keyboard.press('Escape');
    }, 1);
    await s.adds('a text', async () => { await tool(page, 'Text'); await s.click(300, 500); await page.keyboard.type('Plain text'); await page.keyboard.press('Escape'); });
    await s.adds('a section', async () => {
      await drawWith(page, s.settle, 'Section', [100, 600], [500, 800]);
      await s.click(300, 620); await page.keyboard.press('Enter'); await s.settle(); await page.keyboard.type('Sec title'); await page.keyboard.press('Escape');
    });
    await s.adds('a mind map and a branch', async () => {
      await tool(page, 'Mind map'); await s.click(800, 500);
      await page.keyboard.type('Root'); await page.keyboard.press('Tab'); await s.settle(); await page.keyboard.type('Child'); await page.keyboard.press('Escape');
    }, 2);
    await s.adds('a connector', async () => { await drawWith(page, s.settle, 'Connector', [340, 240], [640, 250]); });
    await page.waitForTimeout(1000);
    const app = await s.saved();
    const mcp = await s.viaMcp([
      {type: 'sticky', ref: 'a', x: 300, y: 156, text: 'Hello sticky'},
      {type: 'shape', ref: 'b', shape: 'rect', x: 600, y: 156, width: 156, height: 96, text: 'Shape text'},
      {type: 'text', x: 300, y: 480, text: 'Plain text'},
      {type: 'section', x: 96, y: 580, width: 400, height: 200, text: 'Sec title'},
      {type: 'mindmap', x: 800, y: 456, text: 'Root', children: [{text: 'Child'}]},
      {type: 'connector', from: 'a', to: 'b'},
    ]);
    compare(app, mcp, 'basic objects');
  });

  await step('a frame, a phone, a freehand stroke, a link, a stack with a card', async () => {
    const s = await session('Bob');
    const {page} = s;
    const frame = async key => {
      await page.keyboard.press('w'); await s.settle();
      await tool(page, 'Frames'); await s.settle();
      await page.keyboard.press(key); await s.settle();
    };
    await s.adds('a phone frame', async () => { await frame('3'); await s.click(80, 70); });
    await page.keyboard.press('w'); await s.settle();
    await s.adds('a stroke', async () => {
      await page.keyboard.press('h'); await s.settle();
      await drag(page, [700, 300], [1000, 450], 24);
    });
    await s.adds('a link', async () => {
      await page.mouse.click(1200, 800);
      await page.keyboard.press('k'); await s.settle();
      await page.keyboard.type('https://example.com/page'); await s.settle();
      await page.keyboard.press('Enter'); await page.waitForTimeout(1500);
    });
    await s.adds('a stack and a card', async () => {
      await page.locator('[aria-description="Card mode"]').first().click(); await s.settle();
      await page.mouse.click(1200, 800);
      await page.keyboard.press('s'); await s.settle();
      await s.click(700, 520);
      await page.keyboard.type('To do'); await page.keyboard.press('Escape'); await s.settle();
      await s.click(734, 550);
      await page.keyboard.type('First'); await page.keyboard.press('Escape');
    }, 2);
    await page.waitForTimeout(1000);
    const app = await s.saved();
    const mcp = await s.viaMcp([
      {type: 'frame', frame_type: 'iphone-14', x: 80, y: 22},
      {type: 'freehand', points: [[700, 300], [1000, 450]]},
      {type: 'link', url: 'https://example.com/page', enrich: false, x: 1100, y: 100},
      {type: 'stack', x: 700, y: 480, title: 'To do', cards: ['First']},
    ]);
    compare(app, mcp, 'frame, stroke, link and cards');
  });

  await step('an image, bold text, a line and a window', async () => {
    const s = await session('Erin');
    const {page} = s;
    const png = await page.evaluate(async () => {
      const c = document.createElement('canvas');
      c.width = 300; c.height = 200;
      const g = c.getContext('2d');
      g.fillStyle = '#7cc4ff'; g.fillRect(0, 0, 300, 200);
      g.fillStyle = '#4f9d69'; g.beginPath(); g.moveTo(0, 200); g.lineTo(120, 40); g.lineTo(240, 200); g.fill();
      return c.toDataURL('image/png').split(',')[1];
    });
    await s.adds('an image', async () => {
      await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'mountains.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64')});
      await waitFor(async () => (await objects(page)).some(o => o.attachment?.state === 'completed'), {message: 'the upload', timeout: 15000});
    });
    await s.adds('a sticky with bold text', async () => {
      await page.waitForTimeout(1000);
      await tool(page, 'Sticky note'); await s.click(700, 200);
      await page.keyboard.press('ControlOrMeta+b'); await page.keyboard.type('Bold'); await page.keyboard.press('ControlOrMeta+b');
      await page.keyboard.type(' plain'); await page.keyboard.press('Escape');
    });
    await s.adds('a line', async () => {
      await page.mouse.move(700, 500);
      await page.keyboard.press('w'); await s.settle();
      await page.keyboard.press('l'); await s.settle();
      await drag(page, [700, 500], [1000, 560], 12);
      await page.keyboard.press('Escape'); await page.keyboard.press('w'); await s.settle();
    });
    await s.adds('a window', async () => {
      await page.keyboard.press('w'); await s.settle();
      await tool(page, 'Frames'); await s.settle();
      await page.keyboard.press('2'); await s.settle();
      await s.click(80, 560);
    });
    await page.waitForTimeout(1000);
    const app = await s.saved();
    const mcp = await s.viaMcp([
      {type: 'image', x: 100, y: 100, data_base64: png},
      {type: 'sticky', x: 700, y: 156, runs: null, blocks: [{runs: [{text: 'Bold', bold: true}, ' plain']}]},
      {type: 'wireframe', element: 'divider', x: 700, y: 500, x2: 1000, y2: 560},
      {type: 'frame', frame_type: 'desktop', x: 80, y: 560},
    ]);
    compare(app, mcp, 'image, bold text, line and window');
  });

  await step('a doc, a folder and a tabbed folder', async () => {
    const s = await session('Frank');
    const {page} = s;
    const tree = () => page.evaluate(() => window.__boards.tree());
    let sidebar = false;
    const home = async () => {
      if (!sidebar) await page.keyboard.press('ControlOrMeta+e');
      sidebar = true;
      await page.locator('[id^=navbar]').getByRole('link', {name: 'Private', exact: true}).first().click();
      await s.settle();
    };
    const known = new Set((await tree()).map(i => i.id));
    const made = async what => (await waitFor(async () => (await tree()).find(i => !known.has(i.id) && what(i)), {message: 'the new item'}));
    await home();
    await page.locator('#new-file-page').click();
    await page.waitForTimeout(800);
    await page.keyboard.type('My doc'); await page.keyboard.press('Enter'); await page.keyboard.type('Some text');
    await page.waitForTimeout(1500);
    const doc = await made(i => i.type === 'file' && i.title === 'My doc');
    known.add(doc.id);
    await home();
    await page.getByRole('button', {name: '+ New folder'}).click();
    const folder = await made(i => i.type === 'folder');
    known.add(folder.id);
    await home();
    await page.getByRole('button', {name: '+ New tabbed folder'}).click();
    const tabbed = await made(i => i.type === 'multipage');
    await page.waitForTimeout(1500);
    const kids = (await tree()).filter(i => i.parent === tabbed.id);
    assert.equal(kids.length, 1, 'the tabbed folder starts with a page');
    const get = async id => (await s.call('get_object', {item_id: id})).data;
    const mDoc = (await s.call('create_doc', {workspace_id: await page.evaluate(() => window.__boards.workspaceId()), title: 'My doc', blocks: ['Some text']})).id;
    const ws = await page.evaluate(() => window.__boards.workspaceId());
    const mFolder = (await s.call('create_folder', {workspace_id: ws, title: 'Folder'})).id;
    const mTabbed = (await s.call('create_folder', {workspace_id: ws, title: 'Tabs', tabbed: true})).id;
    const mKids = (await s.call('list_items', {workspace_id: ws, parent_id: mTabbed}));
    assert.equal(mKids.length, 1, 'MCP\'s tabbed folder starts with a page too');
    // A doc's blocks (items of their own, under the doc), in order, each compared on its own.
    const blocksOf = async id => Promise.all((await s.call('get_doc', {doc_id: id})).blocks.slice(1).map(b => get(b.id)));
    const problems = [];
    const a = await get(doc.id), b = await get(mDoc);
    const blocksA = await blocksOf(doc.id), blocksB = await blocksOf(mDoc);
    assert.deepEqual(blocksB.map(x => x[':tag']), blocksA.map(x => x[':tag']), 'the doc has the same kinds of blocks');
    blocksA.forEach((x, i) => problems.push(...shapeDiff(x, blocksB[i]).map(p => `doc block ${i}: ${p}`)));
    problems.push(...shapeDiff(a, b).map(p => `doc: ${p}`));
    problems.push(...shapeDiff(await get(folder.id), await get(mFolder)).map(p => `folder: ${p}`));
    problems.push(...shapeDiff(await get(tabbed.id), await get(mTabbed)).map(p => `tabbed folder: ${p}`));
    problems.push(...shapeDiff(await get(kids[0].id), await get(mKids[0].id)).map(p => `its page: ${p}`));
    assert.ok(!problems.length, `MCP's items differ from the app's:\n  ${problems.join('\n  ')}`);
  });

  // The wireframe components: [name in the picker (or the key), spec for MCP].
  const components = [
    ['key:r', {element: 'rect'}], ['key:o', {element: 'ellipse'}], ['key:g', {element: 'image'}], ['key:v', {element: 'avatar'}],
    ['Checkbox', {element: 'checkbox'}], ['Radio button', {element: 'radio-button'}], ['Tabs', {element: 'h-tabs'}],
    ['Tabs, mobile', {element: 'h-mobile-tabs'}], ['Tabs, vertical', {element: 'v-tabs'}], ['Textarea', {element: 'textarea'}],
    ['Text input', {element: 'input'}], ['Link', {element: 'link'}], ['Button', {element: 'button'}], ['Tag', {element: 'tag'}],
    ['Dropdown', {element: 'dropdown'}], ['Switch', {element: 'toggle'}], ['Slider', {element: 'slider'}],
    ['Progress bar', {element: 'progress-bar'}], ['Tooltip', {element: 'tooltip'}], ['Annotation', {element: 'annotation'}],
    ['Text, lorem', {element: 'lorem-ipsum'}], ['Text, block', {element: 'block-font'}], ['Overlay', {element: 'overlay'}], ['Map', {element: 'map'}],
  ];
  for (const [label, chunk] of [['wireframe shapes and controls', components.slice(0, 12)], ['more wireframe components', components.slice(12)]]) {
    await step(label, async () => {
      const s = await session(label.startsWith('more') ? 'Dana' : 'Carol');
      const {page} = s;
      await page.mouse.move(700, 500);
      await page.keyboard.press('w'); await s.settle();
      let i = 0;
      for (const [name] of chunk) {
        const x = 100 + (i % 4) * 300, y = 100 + Math.floor(i / 4) * 220;
        i++;
        await s.adds(name, async () => {
          if (name.startsWith('key:')) {
            await page.keyboard.press(name.slice(4));
          } else {
            await page.keyboard.press('e');
            await s.settle();
            await page.getByText(name, {exact: true}).first().click();
          }
          await s.settle();
          await s.click(x, y);
          await page.keyboard.press('Escape');
        });
      }
      await page.waitForTimeout(1000);
      const app = await s.saved();
      const mcp = await s.viaMcp(chunk.map(([, spec], j) => ({type: 'wireframe', x: 100 + (j % 4) * 300, y: 100 + Math.floor(j / 4) * 220, ...spec})));
      compare(app, mcp, label);
    });
  }
});
