import {drag, drawWith, rest} from '../lib/ui.mjs';
// A selected connector's label is outlined; dragging it slides the label
// along the line (kept as a length from the nearer end).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 550], [950, 620]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await drag(page, [550, 435], [900, 585]);
    await page.waitForTimeout(600);
    await page.keyboard.type('Yes');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(620, 435);
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    const box = await page.locator('[data-wc="connector-label-handle"]').first().boundingBox();
    await drag(page, [box.x + box.width / 2, box.y + box.height / 2], [700, 440], 10);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('moved');
  }
};
