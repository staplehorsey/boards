import {tool, rest} from '../lib/ui.mjs';
// A board's thumbnail clips a sticky that is in an iPhone frame to the frame
// (a sticky placed inside the phone, overflowing its screen).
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
    await page.mouse.move(420, 400);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(420, 400);
    await settle();
    await page.mouse.click(420, 400);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1100, 700);
    await rest(page);
    await page.getByRole('button', {name: 'Open sidebar', exact: true}).click();
    await settle();
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(1100, 700);
    await page.waitForTimeout(4000);
    await checkpoint('thumbnail');
  }
};
