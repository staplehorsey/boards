// The editor's link menu: on a linked word it shows the address and a Remove link button, which takes
// the link off the word.
import {rest} from '../lib/ui.mjs';

const hrefs = page => page.evaluate(() => (Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n').match(/href/g) || []).length);

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('see docs');
    await settle();
    for (let i = 0; i < 4; i++) await page.keyboard.press('Shift+ArrowLeft');
    await page.keyboard.press('ControlOrMeta+Shift+u');
    await settle();
    // A word with no link opens an empty menu, without Remove link.
    if (await page.locator('[data-wc=remove-link]').count()) throw new Error('Remove link on a word with no link');
    await page.keyboard.type('example.com');
    await page.keyboard.press('Enter');
    await settle();
    if (!(await hrefs(page))) throw new Error('the word was not linked');
    // The same word again: the menu knows its link.
    for (let i = 0; i < 4; i++) await page.keyboard.press('Shift+ArrowLeft');
    await page.keyboard.press('ControlOrMeta+Shift+u');
    await settle();
    await rest(page);
    await checkpoint('menu', {doc: false});
    const input = await page.locator('input[data-fancy-input]').inputValue();
    if (!/example\.com/.test(input)) throw new Error('the menu does not show the address: ' + input);
    await page.locator('[data-wc=remove-link]').click();
    await settle();
    await rest(page);
    if (await hrefs(page)) throw new Error('the link was not removed');
    await checkpoint('removed', {doc: false});
  }
};
