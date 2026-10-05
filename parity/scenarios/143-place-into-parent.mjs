import {drawWith, rest} from '../lib/ui.mjs';
// Objects placed inside a section join it; a sticky placed while a group is
// entered joins the group.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.move(1000, 750);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(1000, 752);
    await settle();
    await page.mouse.click(1000, 752);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('in-group');
    await drawWith(page, settle, 'Section', [100, 650], [700, 990]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(160, 700);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(160, 702);
    await settle();
    await page.mouse.click(160, 702);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('in-section');
  }
};
