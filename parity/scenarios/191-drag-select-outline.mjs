import {drag, rest} from '../lib/ui.mjs';
// A drag selection selects what its rect's edges cross or wholly holds, by
// the object's outline: a rect over an ellipse's bounding-box corner leaves
// the ellipse out; one crossing its edge takes it (BK).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(600, 450);
    await page.keyboard.press('o');
    await settle();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1100, 800);
    await settle();
    // Over the bounding box's top left corner only.
    await drag(page, [560, 420], [612, 468]);
    await settle();
    await rest(page);
    await checkpoint('corner', {doc: false});
    await page.mouse.click(1100, 800);
    await settle();
    // Across the ellipse's edge.
    await drag(page, [560, 420], [640, 490]);
    await settle();
    await rest(page);
    await checkpoint('edge', {doc: false});
  }
};
