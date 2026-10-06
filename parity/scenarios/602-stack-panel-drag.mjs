import {rest} from '../lib/ui.mjs';
// Cards of a stack's panel list are dragged: to another place in the list (a
// slot opens where the card would go) and out onto the board.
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
    for (const title of ['One', 'Two', 'Three']) {
      await page.mouse.move(534, 170);
      await settle();
      await page.mouse.click(534, 170);
      await settle();
      await page.keyboard.type(title);
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.click(520, 730);
    await settle();
    await page.locator('[aria-description="Show cards in sidebar"]').first().click();
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('list', {doc: false});
    await page.mouse.move(1200, 150);
    await page.mouse.down();
    await page.mouse.move(1200, 200, {steps: 6});
    await page.mouse.move(1200, 330, {steps: 8});
    await rest(page);
    await checkpoint('carrying', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('reordered');
    await page.mouse.move(1200, 150);
    await page.mouse.down();
    await page.mouse.move(1000, 300, {steps: 6});
    await page.mouse.move(850, 400, {steps: 8});
    await rest(page);
    await checkpoint('onto-board', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('dropped');
  }
};
