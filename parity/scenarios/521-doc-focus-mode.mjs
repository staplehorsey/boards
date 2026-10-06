import {rest} from '../lib/ui.mjs';
// A doc's focus mode: the chrome goes, the text keeps the caret's line in the
// middle with the other paragraphs dimmed, the options menu holds the three
// switches, and Esc leaves it.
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
    await page.keyboard.type('# Heading one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Some text under it');
    await page.keyboard.press('Enter');
    await page.keyboard.type('More text');
    await settle();
    await rest(page);
    await page.getByRole('button', {name: 'Focus mode'}).first().click();
    await page.waitForTimeout(1200);
    await rest(page);
    await checkpoint('focus');
    await page.mouse.click(1370, 933);
    await settle();
    await rest(page);
    await checkpoint('options');
    await page.mouse.click(1370, 933);
    await page.waitForTimeout(300);
    await page.locator('[aria-description="Exit focus mode"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('left');
  }
};
