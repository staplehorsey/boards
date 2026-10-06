import {rest} from '../lib/ui.mjs';
// A doc's text size and layout menu: its header with the shortcuts, Narrow and
// Wide, Large, Medium and Small; picking a size or a width sets the text and
// the column.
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
    await settle();
    await rest(page);
    await page.getByRole('button', {name: 'Text size and layout'}).first().click();
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.getByText('Large', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('large');
    await page.getByRole('button', {name: 'Text size and layout'}).first().click();
    await page.waitForTimeout(300);
    await page.getByText('Wide', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('large-wide');
    await page.getByRole('button', {name: 'Text size and layout'}).first().click();
    await page.waitForTimeout(300);
    await page.getByText('Small', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('small-wide');
  }
};
