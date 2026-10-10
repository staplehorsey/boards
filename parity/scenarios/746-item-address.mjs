// A new board or doc puts its address in the bar, and so does opening another item from the
// sidebar; Back goes to the item before, which opens again (the original's router navigation).
import {rest} from '../lib/ui.mjs';

const shortId = page => new URL(page.url()).pathname.split('/').pop().split('-').pop();

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await settle();
    if (new URL(page.url()).pathname !== '/') throw new Error('the app starts at ' + page.url());
    const made = [];
    for (const kind of ['Board', 'Doc']) {
      await page.locator('[aria-label="Create new..."]').first().click({force: true});
      await settle();
      await page.getByText(kind, {exact: true}).first().click();
      await page.waitForFunction(() => location.pathname.length > 1 && location.pathname.split('/').pop() !== sessionStorage.getItem('u3-last'), null, {timeout: 10000});
      await page.evaluate(() => sessionStorage.setItem('u3-last', location.pathname.split('/').pop()));
      made.push(shortId(page));
    }
    if (made[0] === made[1]) throw new Error('the doc has the board\'s address');
    await page.getByText('Untitled board', {exact: true}).first().click();
    await page.waitForFunction(id => !location.pathname.endsWith(id), made[1], {timeout: 10000});
    await page.goBack();
    await page.waitForFunction(id => location.pathname.endsWith(id), made[1], {timeout: 10000});
    // The doc is open again: its editor shows.
    await page.waitForSelector('[data-wc=editor-page]', {timeout: 10000});
    await settle();
    await rest(page);
    await checkpoint('back', {doc: false});
  }
};
