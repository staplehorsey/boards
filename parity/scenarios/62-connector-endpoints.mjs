import {drawWith, rest} from '../lib/ui.mjs';
// A connector's endpoint menus change each end's style.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    const bar = page.locator('[data-wc="contextbar"]');
    await bar.locator('[aria-description="To endpoint"]').first().locator('xpath=following-sibling::button').first().click();
    await settle();
    await rest(page);
    await checkpoint('to-menu', {doc: false});
    await bar.locator('[aria-description="Circle"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('to-circle');
    await bar.locator('[aria-description="From endpoint"]').first().locator('xpath=following-sibling::button').first().click();
    await settle();
    await bar.locator('[aria-description="One or many"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('from-one-many');
  }
};
