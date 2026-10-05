import {rest} from '../lib/ui.mjs';
// In a sticky's editor: control-backspace deletes a word, shift-enter breaks the line, inline code gets its
// box, and shift-arrows select a word that defmod-b and defmod-shift-x mark.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('Plain words more');
    await page.keyboard.press('Control+Backspace');
    await page.keyboard.press('Shift+Enter');
    await page.keyboard.press('ControlOrMeta+Shift+k');
    await page.keyboard.type('code');
    await page.keyboard.press('ControlOrMeta+Shift+k');
    await page.keyboard.type(' here');
    await settle();
    await checkpoint('typed', {doc: false});
    for (let i = 0; i < 4; i++) await page.keyboard.press('Shift+ArrowLeft');
    await page.keyboard.press('ControlOrMeta+b');
    await page.keyboard.press('ControlOrMeta+Shift+x');
    await settle();
    await checkpoint('marked', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
