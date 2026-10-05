import {tool, rest} from '../lib/ui.mjs';
// A sticky placed in an iPhone frame joins it and is clipped to the phone's
// rounded screen.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(900, 600);
    await page.keyboard.press('w');
    await settle();
    await tool(page, 'Frames');
    await settle();
    await page.mouse.move(900, 600);
    await settle();
    await page.keyboard.press('3');
    await settle();
    await page.mouse.move(80, 70);
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.click(80, 70);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(95, 160);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(95, 162);
    await settle();
    await page.mouse.click(95, 162);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1100, 700);
    await rest(page);
    await checkpoint('clipped');
  }
};
