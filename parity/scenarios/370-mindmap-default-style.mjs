import {tool, rest} from '../lib/ui.mjs';
// A mind map root made bold and saved as the default style (Ctrl+Shift+D):
// the next mind map starts bold.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(450, 350);
    await settle();
    await page.keyboard.type('First');
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.press('ControlOrMeta+b');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+d');
    await settle();
    await page.keyboard.press('Escape');
    await tool(page, 'Mind map');
    await page.mouse.click(450, 650);
    await settle();
    await page.keyboard.type('Second');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.move(1000, 850);
    await rest(page);
    await checkpoint('second-root');
  }
};
