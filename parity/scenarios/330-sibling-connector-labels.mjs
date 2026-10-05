import {drawWith, rest} from '../lib/ui.mjs';
// Two connectors between the same shapes: the second one's line is cut
// around the first one's label.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [970, 470]);
    await page.mouse.click(300, 800);
    await settle();
    await page.locator('[aria-description="Connector"]').first().click();
    await page.mouse.move(580, 435);
    await page.mouse.down();
    await page.mouse.move(700, 436, {steps: 6});
    await page.mouse.move(900, 435, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.keyboard.type('Hello world');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(300, 800);
    await settle();
    await drawWith(page, settle, 'Connector', [612, 437], [858, 437]);
    await page.mouse.click(300, 800);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('cut');
  }
};
