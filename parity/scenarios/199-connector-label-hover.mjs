import {tool, drag, rest} from '../lib/ui.mjs';
// A connector with a label hovers with both its line and its label's box
// outlined (the :connector OMg).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Connector');
    await drag(page, [500, 435], [900, 435]);
    await settle();
    await page.waitForTimeout(400);
    await page.keyboard.type('yes');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1100, 800);
    await settle();
    await page.mouse.move(600, 440, {steps: 6});
    await page.mouse.move(620, 433, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('hover', {doc: false});
  }
};
