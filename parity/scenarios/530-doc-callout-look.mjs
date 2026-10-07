import {rest} from '../lib/ui.mjs';
// A callout's button opens a menu with the icons and a row of colors; picking
// a color changes the callout.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('My title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/callout');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('A callout text');
    await settle();
    await rest(page);
    await checkpoint('callout');
    await page.locator('[aria-description="Change appearance"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.locator('[aria-label="purple"], [aria-label="dark-purple"]').first().click().catch(async () => {
      await page.mouse.click(476, 554);
    });
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('purple');
  }
};
