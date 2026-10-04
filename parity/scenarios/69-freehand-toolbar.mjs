import {drag, rest} from '../lib/ui.mjs';
// The freehand toolbar: the pen's thick stroke, the highlighter (its colors)
// and the eraser, then a thick pen stroke.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await rest(page);
    await checkpoint('pen', {doc: false});
    await page.locator('[aria-description="Thick marker"]').first().click();
    await settle();
    await page.locator('[aria-description="Highlighter"]').first().click();
    await settle();
    await page.mouse.move(700, 700);
    await rest(page);
    await checkpoint('highlighter', {doc: false});
    await page.locator('[aria-description="Eraser"]').first().click();
    await settle();
    await page.mouse.move(700, 700);
    await rest(page);
    await checkpoint('eraser', {doc: false});
    await page.locator('[aria-description="Marker"]').first().click();
    await settle();
    await drag(page, [500, 500], [800, 650], 24);
    await settle();
    await rest(page);
    await checkpoint('stroke');
  }
};
