import {drawWith, rest} from '../lib/ui.mjs';
// The board menu's Paste puts the clipboard's objects where it was opened;
// the object menu's Cut takes the selection.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await page.keyboard.press('ControlOrMeta+c');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(900, 600, {button: 'right'});
    await settle();
    await page.waitForTimeout(300);
    await page.getByRole('menuitem').filter({hasText: /^Paste(?! as)/}).first().click();
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pasted-at');
    await page.mouse.click(550, 420, {button: 'right'});
    await settle();
    await page.waitForTimeout(300);
    await page.getByRole('menuitem').filter({hasText: /^Cut/}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('cut');
  }
};
