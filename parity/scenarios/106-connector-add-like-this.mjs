import {drag, drawWith, rest} from '../lib/ui.mjs';
// A connector's Add like this picks the connector tool to draw connectors
// with its endpoints and style.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 650], [950, 720]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    const bar = page.locator('[data-wc="contextbar"]');
    await bar.locator('[aria-description="To endpoint"]').first().locator('xpath=following-sibling::button').first().click();
    await settle();
    await bar.locator('[aria-description="Circle"]').first().click();
    await settle();
    await page.waitForTimeout(300);
    await bar.locator('[aria-description="Add like this"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('tool', {doc: false});
    await drag(page, [550, 435], [900, 685]);
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 900);
    await rest(page);
    await checkpoint('added');
  }
};
