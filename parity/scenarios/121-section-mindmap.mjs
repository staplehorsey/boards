import {tool, rest} from '../lib/ui.mjs';
// Wrapping a selected mind map node in a section takes its whole map: the
// root and every node under it go into the section.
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
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('child-selected');
    // Right-click the selected child.
    await page.mouse.click(725, 495, {button: 'right'});
    await settle();
    await page.locator('[role="menuitem"]', {hasText: 'Wrap in section'}).first().click();
    await settle();
    await page.keyboard.type('Map');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('wrapped');
  }
};
