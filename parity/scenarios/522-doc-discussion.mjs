import {rest} from '../lib/ui.mjs';
// A doc's discussion: the prompt opens a composer under the text, a comment
// makes a thread with a reply field, and the comments menu in the titlebar
// shows its switches.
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
    await page.keyboard.type('Para one with some words');
    await settle();
    await rest(page);
    await page.locator('[aria-label="Comments"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 600);
    await page.waitForTimeout(300);
    await page.getByText('Start a discussion…').first().click();
    await settle();
    await rest(page);
    await page.keyboard.type('A first discussion comment');
    await settle();
    await rest(page);
    await checkpoint('composer');
    await page.getByRole('button', {name: 'Comment', exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('posted');
  }
};
