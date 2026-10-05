import {rest} from '../lib/ui.mjs';
// defmod-b and defmod-i while typing in a sticky mark what comes next, so one
// line mixes plain, bold, bold italic and italic runs.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('Plain ');
    await page.keyboard.press('ControlOrMeta+b');
    await page.keyboard.type('bold ');
    await page.keyboard.press('ControlOrMeta+i');
    await page.keyboard.type('both');
    await page.keyboard.press('ControlOrMeta+b');
    await page.keyboard.type(' it');
    await page.keyboard.press('ControlOrMeta+i');
    await page.keyboard.type(' end');
    await settle();
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
