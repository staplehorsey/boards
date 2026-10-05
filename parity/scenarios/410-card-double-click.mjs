import {rest} from '../lib/ui.mjs';
// In card mode a double click on empty canvas adds a card there that takes a
// title; the card's bar changes its size and color.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.dblclick(500, 300);
    await settle();
    await page.keyboard.type('Write the plan');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('added');
    await page.locator('[aria-description="Large"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('large', {doc: false});
    await page.locator('[aria-label="color"]').first().click();
    await settle();
    await page.locator('[aria-label="Pink"]').first().click();
    await settle();
    await page.locator('[aria-description="Small"]').first().click();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('small-pink');
  }
};
