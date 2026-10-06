import {rest} from '../lib/ui.mjs';
// The assignee button of a card's bar opens a list of people to pick from, with
// a field to search them; offline there is nobody and it says "No Results".
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('Shift+C');
    await settle();
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Hello');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('card');
    await page.mouse.click(820, 355);
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('picker');
    await page.keyboard.type('zz');
    await settle();
    await checkpoint('searched', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('cleared', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('closed', {doc: false});
  }
};
