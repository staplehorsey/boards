import {rest} from '../lib/ui.mjs';
// Many misspelled blocks at once: all of them are underlined in the end,
// however the checking is shared among events.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Title');
    for (let i = 0; i < 14; i++) {
      await page.keyboard.press('Enter');
      await page.keyboard.insertText('teh quik brwn foxx jumpd ovr lazee dogs number ' + i);
    }
    await page.waitForTimeout(1500);
    await settle();
    await rest(page);
    await checkpoint('underlined');
  }
};
