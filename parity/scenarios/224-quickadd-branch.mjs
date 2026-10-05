import {drawWith, rest} from '../lib/ui.mjs';
// A shape that already has a connected shape to its right: its right
// quick-add arrow shows that the next one branches off, and adds it there.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('q');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [400, 400], [520, 470]);
    await rest(page);
    await page.locator('[data-wc="quickadd-connector-right"]').first().click();
    await settle();
    await rest(page);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(300, 850);
    await settle();
    await page.mouse.click(460, 435);
    await settle();
    await rest(page);
    await page.locator('[data-wc="quickadd-connector-right"]').first().hover();
    await settle();
    await page.waitForTimeout(400);
    await checkpoint('branch-icon', {doc: false});
    await page.locator('[data-wc="quickadd-connector-right"]').first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(300, 850);
    await rest(page);
    await checkpoint('branched');
  }
};
