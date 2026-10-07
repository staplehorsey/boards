// Markdown import (original: page.state.import-markdown): .md and .markdown
// files dropped on a folder page become docs in it, named after the files,
// with their headings, lists, checklists, quotes, code and marks, and a front
// matter as callouts; a file over 1 MB is skipped and says so; other files
// are left alone.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/markdown-import-ui.mjs
import {BASE, api, assert, login, run, step, waitFor} from './lib.mjs';

const RELEASE = `---
status: draft
owner: Ann
---
# Release plan

Ship **bold** ideas with [links](https://example.com).

## Steps
- First step
- Second step
- [x] Done item
- [ ] Open item
1. One
2. Two

> A quote

\`\`\`js
const x = 1;
\`\`\`
`;

await run('markdown import', async browser => {
  const {page} = await login(browser, 'MdAlice');
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'md'});
  let rpc = 0;
  const tool = async (name, args) => {
    const r = (await (await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++rpc, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const folder = (await tool('create_folder', {workspace_id: workspaceId, title: 'Imports'})).id;
  const docsIn = async () => (await api(page, 'items.list', {'parent-id': folder}))
    .filter(i => i['item-type'] === 'file' && !i.deleted);

  await step('dropped markdown files become docs in the folder, the rest are left alone', async () => {
    await page.goto(`${BASE}/?item=${folder}`);
    await page.locator('[data-wc="folder-content"]').waitFor();
    await page.evaluate(([release]) => {
      const dt = new DataTransfer();
      dt.items.add(new File([release], 'Release plan.md', {type: 'text/markdown'}));
      dt.items.add(new File(['Just *one* line'], 'Tiny.markdown', {type: ''}));
      dt.items.add(new File(['x'.repeat(1024 * 1024 + 10)], 'Huge.md', {type: 'text/markdown'}));
      dt.items.add(new File(['not markdown'], 'notes.txt', {type: 'text/plain'}));
      const el = document.querySelector('[data-wc="folder-content"]');
      el.dispatchEvent(new DragEvent('dragover', {dataTransfer: dt, bubbles: true, cancelable: true}));
      el.dispatchEvent(new DragEvent('drop', {dataTransfer: dt, bubbles: true, cancelable: true}));
    }, [RELEASE]);
    await page.getByText('File too large to import').waitFor();
    await waitFor(async () => (await docsIn()).length === 2, {message: 'two docs on the server', timeout: 15000});
    assert.deepEqual((await docsIn()).map(d => d.title).sort(), ['Release plan', 'Tiny']);
  });

  await step('the doc has the markdown\'s structure and marks, the front matter as callouts', async () => {
    const release = (await docsIn()).find(d => d.title === 'Release plan');
    const doc = await tool('get_doc', {doc_id: release['item-id']});
    const blocks = doc.blocks.filter(b => b.tag !== 'title' && (b.text !== '' || b.tag !== 'p'));
    const find = text => blocks.find(b => (b.text ?? '').startsWith(text));
    assert.match(JSON.stringify(blocks.slice(0, 2)), /status: draft[\s\S]*owner: Ann/);
    assert.equal(find('Release plan').tag, 'h1');
    assert.equal(find('Steps').tag, 'h2');
    assert.equal(find('First step').tag, 'ul');
    assert.equal(find('Done item').tag, 'checklist');
    assert.equal(find('One').tag, 'ol');
    assert.equal(find('const x = 1;').tag, 'code-block');
    assert.ok(find('A quote'), 'the quote');
    await page.goto(`${BASE}/?item=${release['item-id']}`);
    await page.getByText('Ship').first().waitFor();
    // Bold and the link are marks in the doc.
    assert.equal(await page.locator('b, strong').filter({hasText: 'bold'}).count() > 0, true);
    assert.equal(await page.locator('a[href="https://example.com"]').count() > 0, true);
    await page.getByText('owner:').first().waitFor();
  });
});
