import {tool, rest} from '../lib/ui.mjs';
// Words the dictionary doesn't know are underlined while a note is edited,
// and the underline goes once the word is spelled right. Typing goes on
// where the caret was while the underlines come and go.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type('Helo wrld this is a tset ');
    await page.waitForTimeout(1500);
    await rest(page);
    await checkpoint('typed');
    // Spelled right again.
    await page.keyboard.press('Backspace', {delay: 50});
    for (let i = 0; i < 4; i++) await page.keyboard.press('Backspace');
    await page.keyboard.type('test ');
    await page.waitForTimeout(1500);
    // A word typed after a pause goes at the caret.
    await page.keyboard.type("don't mroe");
    await page.waitForTimeout(1500);
    await rest(page);
    await checkpoint('fixed');
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('done');
  }
};
