import {rest} from '../lib/ui.mjs';
// While a sticky is edited, the bar's Bold button and the strikethrough item
// of its more formatting menu mark the selected word, and show it marked;
// the list button makes the edited paragraph a list item.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('Plain bold');
    await settle();
    for (let i = 0; i < 4; i++) await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    await page.locator('[aria-description="Bold"]').first().click();
    await settle();
    await page.locator('[aria-description="More formatting options"]').first().click();
    await settle();
    await page.getByText('Strikethrough', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('marked', {doc: false});
    await page.locator('[aria-description="Bulleted list"]').first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
