import {tool, rest} from '../lib/ui.mjs';
// Resting the pointer on a misspelled word opens its menu with suggestions;
// picking one replaces the word.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type('Hello wrld and more ');
    await page.waitForTimeout(2500);
    const word = page.locator('[class*="us-dda37dc9"]').first();
    await word.hover();
    await page.waitForTimeout(1500);
    await rest(page);
    await checkpoint('menu');
    await page.getByText('world', {exact: true}).last().click();
    await settle();
    await rest(page);
    await checkpoint('replaced');
  }
};
