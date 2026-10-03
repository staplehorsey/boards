import {drag, rest} from '../lib/ui.mjs';
// Resizing a freehand drawing by its corner scales the stroke.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await drag(page, [500, 500], [800, 650], 24);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(650, 575);
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await drag(page, [800, 650], [900, 700]);
    await settle();
    await rest(page);
    await checkpoint('resized');
  }
};
