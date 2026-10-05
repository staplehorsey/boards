import {rest} from '../lib/ui.mjs';
// The board menu's Paste as lists what the clipboard can be pasted as; Plain
// text puts its lines in a text object where the menu was opened, as Paste
// does.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => navigator.clipboard.writeText('Hello world\nSecond line'));
    await page.mouse.click(400, 300, {button: 'right'});
    await settle();
    await page.waitForTimeout(300);
    await page.getByRole('menuitem').filter({hasText: /^Paste as/}).first().hover();
    await settle();
    await page.waitForTimeout(500);
    await page.getByRole('menuitem').filter({hasText: /^Plain text/}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pasted');
    // The plain Paste also puts text where the menu was opened.
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(900, 600, {button: 'right'});
    await settle();
    await page.waitForTimeout(300);
    await page.getByRole('menuitem').filter({hasText: /^Paste(?! as)/}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pasted-at');
  }
};
