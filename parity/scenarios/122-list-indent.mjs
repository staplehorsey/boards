import {place, rest} from '../lib/ui.mjs';
// Tab and shift-Tab indent a sticky's numbered list items, Enter on an
// empty item takes it a level out, and the note's text shrinks to fit as
// the list grows.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 450, 'one');
    await page.locator('[aria-description="More block types"]').first().click();
    await settle();
    await page.getByText('Numbered list', {exact: true}).first().click();
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('Enter');
    await page.keyboard.type('two');
    await page.keyboard.press('Enter');
    await page.keyboard.type('three');
    await page.keyboard.press('Tab');
    await page.keyboard.press('Enter');
    await page.keyboard.type('four');
    await page.keyboard.press('Tab');
    await page.keyboard.press('Enter');
    await page.keyboard.type('five');
    await page.keyboard.press('Tab');
    await page.keyboard.press('Enter');
    await page.keyboard.press('Enter');
    await page.keyboard.type('six');
    await page.keyboard.press('Shift+Tab');
    await settle();
    await checkpoint('editing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
