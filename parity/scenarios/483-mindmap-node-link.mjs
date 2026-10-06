import {tool, rest} from '../lib/ui.mjs';
// The Add link button of a selected mind map node opens the link menu for
// the whole node; its url shows as a link button beside the node.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Docs');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await page.locator('[data-wc="contextbar"] [aria-description="Add link"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('menu', {doc: false});
    await page.keyboard.type('example.com');
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.click(300, 800);
    await settle();
    await rest(page);
    await checkpoint('linked');
    // The button opens the link.
    page.context().on('page', p => p.close().catch(() => {}));
    await page.mouse.move(595, 492);
    await rest(page);
    await checkpoint('hover', {doc: false});
    await page.mouse.click(595, 492);
    await settle();
    await rest(page);
    await checkpoint('clicked');
  }
};
