import {drawWith, rest} from '../lib/ui.mjs';
// The other endpoint styles, on a vertical connector.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 300], [700, 370]);
    await drawWith(page, settle, 'Diagram shapes', [600, 600], [700, 670]);
    await drawWith(page, settle, 'Connector', [650, 335], [650, 635]);
    await page.waitForTimeout(400);
    const bar = page.locator('[data-wc="contextbar"]');
    const pick = async (end, name) => {
      await bar.locator(`[aria-description="${end} endpoint"]`).first().locator('xpath=following-sibling::button').first().click();
      await settle();
      await bar.locator(`[aria-description="${name}"]`).first().click();
      await settle();
      await rest(page);
    };
    await pick('To', 'Diamond');
    await checkpoint('to-diamond');
    await pick('From', 'Fork');
    await checkpoint('from-fork');
    await pick('To', 'Zero or one');
    await checkpoint('to-zero-one');
    await pick('From', 'One');
    await checkpoint('from-one');
  }
};
