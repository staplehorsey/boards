import {rest} from '../lib/ui.mjs';
// defmod-z in a sticky's editor undoes the editor's own steps: a deletion,
// a line break with what was typed after it, a word; defmod-shift-z redoes.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('abc def');
    await settle();
    await page.keyboard.press('Enter');
    await page.keyboard.type('ghi');
    await page.keyboard.press('Backspace');
    await settle();
    for (let i = 0; i < 3; i++) {
      await page.keyboard.press('ControlOrMeta+z');
      await settle();
    }
    await checkpoint('undone', {doc: false});
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await settle();
    await page.keyboard.type('X');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
