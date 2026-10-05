import {drawWith, rest} from '../lib/ui.mjs';
// A dashed connector, and a thick one with a fork.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    const bar = page.locator('[data-wc="contextbar"]');
    await bar.locator('[aria-description="Dash"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('dashed');
    await drawWith(page, settle, 'Connector', [550, 455], [900, 460]);
    await page.waitForTimeout(400);
    await bar.locator('[aria-description="Fill"]').first().click();
    await settle();
    await bar.locator('[aria-description="From endpoint"]').first().locator('xpath=following-sibling::button').first().click();
    await settle();
    await bar.locator('[aria-description="Fork"]').first().click();
    await settle();
    await page.mouse.click(300, 850);
    await rest(page);
    await checkpoint('thick-fork');
  }
};
