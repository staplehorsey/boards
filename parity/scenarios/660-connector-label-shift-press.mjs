import {drawWith, rest} from '../lib/ui.mjs';
// A shift-press on the label of a selected connector keeps it selected and
// does not start editing the label (wLg): the connector joins the selection
// and the press starts moving the selection.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 550], [950, 620]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    const {drag} = await import('../lib/ui.mjs');
    await drag(page, [550, 435], [900, 585]);
    await page.waitForTimeout(600);
    await page.keyboard.type('Yes');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(620, 435);
    await settle();
    const box = await page.locator('[data-wc="connector-label-handle"]').first().boundingBox();
    const x = box.x + box.width / 2, y = box.y + box.height / 2;
    await page.keyboard.down('Shift');
    await page.mouse.move(x, y);
    await page.mouse.down();
    await page.mouse.up();
    await page.keyboard.up('Shift');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('shift-pressed');
  }
};
