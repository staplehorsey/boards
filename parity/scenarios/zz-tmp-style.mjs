import {drawWith, rest} from '../lib/ui.mjs';
// defmod-alt-c copies a shape's style and defmod-alt-v gives it to the
// selected shape; the menu's Paste style does the same.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 500]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1060, 500]);
    await drawWith(page, settle, 'Diagram shapes', [600, 650], [760, 750]);
    await page.mouse.click(680, 410);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] [aria-label="Blue"]').first().click();
    await settle();
    await checkpoint('colored');
    await page.keyboard.press('ControlOrMeta+Alt+c');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(980, 410);
    await settle();
    await checkpoint('copied');
    await page.keyboard.press('ControlOrMeta+Alt+v');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 900);
    await rest(page);
    await checkpoint('pasted');
    await page.mouse.click(680, 660, {button: 'right'});
    await settle();
    await page.waitForTimeout(300);
    await page.getByRole('menuitem').filter({hasText: /^Paste style/}).first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 900);
    await rest(page);
    await checkpoint('menu');
  }
};
