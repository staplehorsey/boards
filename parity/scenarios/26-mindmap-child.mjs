import {tool, rest} from '../lib/ui.mjs';
// Tab on a mind map node adds a child node and edits it; defmod-enter adds a
// sibling; deleting a node deletes its subtree. Root → Child, Two, Three;
// Three → Deep.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Child');
    await checkpoint('child-editing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('child-added');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('ControlOrMeta+Enter');
    await settle();
    await page.keyboard.type('Two');
    await page.keyboard.press('ControlOrMeta+Enter');
    await settle();
    await page.keyboard.type('Three');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Deep');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('tree');
    // Three (on top, with Deep under it) goes with its subtree.
    await page.mouse.click(728, 420);
    await settle();
    await page.keyboard.press('Delete');
    await settle();
    await rest(page);
    await checkpoint('deleted');
  }
};
