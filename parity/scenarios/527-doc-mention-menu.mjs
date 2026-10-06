import {rest} from '../lib/ui.mjs';
// Typing @ in a doc opens the mention menu under it (empty without a server);
// the @ shows in the trigger color meanwhile; Escape closes it.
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
    await page.keyboard.type('Hello @');
    await settle();
    await rest(page);
    await checkpoint('open');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('closed');
  }
};
