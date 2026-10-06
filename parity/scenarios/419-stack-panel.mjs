import {rest} from '../lib/ui.mjs';
// A stack holds as many cards as it has slots and says how many more there
// are; its panel lists them all.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 900);
    await page.keyboard.press('s');
    await settle();
    await page.mouse.click(500, 140);
    await settle();
    await page.keyboard.type('Backlog');
    await page.keyboard.press('Escape');
    await settle();
    for (const title of ['One', 'Two', 'Three', 'Four', 'Five', 'Six']) {
      await page.mouse.move(534, 170);
      await settle();
      await page.mouse.click(534, 170);
      await settle();
      await page.keyboard.type(title);
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.move(1200, 900);
    await rest(page);
    await checkpoint('full');
    await page.mouse.click(520, 730);
    await settle();
    await page.locator('[aria-description="Show cards in sidebar"]').first().click();
    await settle();
    await page.mouse.move(900, 900);
    await rest(page);
    await checkpoint('panel', {doc: false});
  }
};
