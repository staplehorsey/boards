// A link object's bar has an Add text button: the text typed replaces the address on the card, and
// emptying it brings the address back.
import {rest} from '../lib/ui.mjs';

const docText = page => page.evaluate(() => Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n'));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('k');
    await settle();
    await rest(page);
    await page.keyboard.type('https://example.com/page');
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await page.locator('[aria-description="Add text"]').first().click();
    await settle();
    await page.keyboard.type('Docs home');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('text', {doc: false});
    if (!(await docText(page)).includes('Docs home')) throw new Error('the link did not take the text');
    // The bar now says Edit text. (A button's aria-description is replaced by
    // aria-describedby while its tooltip shows, so the pointer goes away first.)
    await page.mouse.move(300, 900);
    await settle();
    if (!(await page.locator('[aria-description="Edit text"]').count())) throw new Error('the bar still says Add text');
  }
};
