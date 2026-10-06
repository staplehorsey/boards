import {rest} from '../lib/ui.mjs';
// Components with several options: tabs side by side or one under another,
// a checkbox's and a radio group's options, and a dropdown's.
const ITEMS = [['Tabs', 100, 120, ['Home', 'Settings', 'Help']], ['Tabs, vertical', 500, 120, ['General', 'Profile']],
  ['Checkbox', 100, 400, ['One', 'Two', 'Three']], ['Radio button', 500, 400, ['Small', 'Large']],
  ['Dropdown', 100, 700, ['English', 'French']]];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, x, y, texts] of ITEMS) {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Control+a');
      for (let i = 0; i < texts.length; i++) {
        await page.keyboard.type(texts[i]);
        if (i < texts.length - 1) await page.keyboard.press('Enter');
        await settle();
      }
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.click(1380, 440);
    await rest(page);
    await checkpoint('multi');
  }
};
