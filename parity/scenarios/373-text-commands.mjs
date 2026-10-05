import {tool, rest} from '../lib/ui.mjs';
// The command menu lists the text commands of a selected text object; the
// text size, bulleted list and bold commands change it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Text');
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Hello world');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(900, 800);
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('text');
    await settle();
    await rest(page);
    await checkpoint('search', {doc: false});
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('increase text size');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('bulleted');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('bold');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.move(900, 800);
    await rest(page);
    await checkpoint('applied');
  }
};
