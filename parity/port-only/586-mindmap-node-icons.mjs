// A mind map node takes an icon from its context bar; it draws left of the text (the node grows to
// hold it) and moves right when placed there.
import {rest} from '../lib/ui.mjs';

const docText = page => page.evaluate(() => Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n'));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('m');
    await settle();
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Docs');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await page.locator('[data-wc=add-icon-option]').click();
    await page.waitForTimeout(500);
    await page.keyboard.type('book');
    await page.waitForFunction(() => document.querySelectorAll('[data-wc=icon-button]').length > 0, null, {timeout: 8000});
    await page.waitForTimeout(500);
    await page.locator('[data-wc=icon-button]').first().click();
    await page.waitForTimeout(800);
    await checkpoint('icon', {doc: false});
    const doc = await docText(page);
    if (!/"book/.test(doc)) throw new Error('the node did not take an icon');
    if ((doc.match(/data-icon-name/g) || []).length < 1) throw new Error('the node draws no icon');
    await page.locator('[data-wc=add-icon-option]').click();
    await page.waitForTimeout(500);
    // The footer's Remove takes the icon off again.
    await page.getByRole('button', {name: 'Remove', exact: true}).click();
    await page.waitForTimeout(700);
    if (/data-icon-name/.test(await docText(page))) throw new Error('the icon was not removed');
    await checkpoint('removed', {doc: false});
  }
};
