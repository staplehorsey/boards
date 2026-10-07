// Dropping a `.boards` file on a folder page imports it into the folder.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/folder-drop.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

const tree = page => page.evaluate(() => window.__boards.tree());

await run('folder drop', async browser => {
  const {page} = await login(browser, 'Alice');
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  await step('a dropped .boards file becomes a board in the folder', async () => {
    // The board's own export, as a file a person would drop.
    await page.evaluate(async id => {
      const res = await fetch('/api/workspace.export', {method: 'POST', credentials: 'same-origin',
        headers: {'content-type': 'application/json'}, body: JSON.stringify({params: {'item-id': id}})});
      window.__dropFile = new File([await res.arrayBuffer()], 'copy.boards', {type: 'application/zip'});
    }, boardId);
    // Open the folder page: Private.
    await page.getByRole('link', {name: 'Private', exact: true}).first().click();
    await page.locator('[data-wc="folder-content"]').waitFor();
    const before = (await tree(page)).filter(i => i.type === 'file').length;
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.items.add(window.__dropFile);
      const el = document.querySelector('[data-wc="folder-content"]');
      el.dispatchEvent(new DragEvent('dragover', {dataTransfer: dt, bubbles: true, cancelable: true}));
      el.dispatchEvent(new DragEvent('drop', {dataTransfer: dt, bubbles: true, cancelable: true}));
    });
    await waitFor(async () => (await tree(page)).filter(i => i.type === 'file').length === before + 1, {message: 'the imported board'});
  });
});
