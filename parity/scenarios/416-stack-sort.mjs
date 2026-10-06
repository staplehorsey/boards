import {rest} from '../lib/ui.mjs';
// A stack sorts its cards from its bar: oldest first puts the first card
// added back on top.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('s');
    await settle();
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.type('To do');
    await page.keyboard.press('Escape');
    await settle();
    for (const title of ['First', 'Second', 'Third']) {
      await page.mouse.move(534, 330);
      await settle();
      await page.mouse.click(534, 330);
      await settle();
      await page.keyboard.type(title);
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('added');
    // Select the stack by its empty bottom, then sort.
    await page.mouse.click(620, 800);
    await settle();
    await page.locator('[aria-description="Sort by"]').first().click();
    await settle();
    await checkpoint('menu', {doc: false});
    await page.getByText('Oldest', {exact: true}).first().click();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('oldest');
  }
};
