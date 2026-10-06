// Zoom mode (z, alt-z): a click zooms in (out) on the point, a drag zooms to its rectangle.
import {rest} from '../lib/ui.mjs';
const zoomLabel = page => page.locator('button', {hasText: /^\d+%$/}).first().innerText();
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    const before = parseInt(await zoomLabel(page), 10);
    await page.keyboard.down('z');
    await settle();
    if (!(await page.locator('[data-wc=zoom-mode-overlay]').count())) throw new Error('z did not start the zoom mode');
    await checkpoint('mode', {doc: false});
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.up('z');
    await settle();
    const zoomed = parseInt(await zoomLabel(page), 10);
    if (!(zoomed > before)) throw new Error(`a click did not zoom in: ${before}% -> ${zoomed}%`);
    if (await page.locator('[data-wc=zoom-mode-overlay]').count()) throw new Error('the mode stayed on after the key was released');
    // Alt-z zooms out; a drag zooms to the dragged rectangle.
    await page.keyboard.down('Alt');
    await page.keyboard.down('z');
    await settle();
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.up('z');
    await page.keyboard.up('Alt');
    await settle();
    const out = parseInt(await zoomLabel(page), 10);
    if (!(out < zoomed)) throw new Error(`a click in zoom-out mode did not zoom out: ${zoomed}% -> ${out}%`);
    await page.keyboard.down('z');
    await settle();
    await page.mouse.move(500, 400);
    await page.mouse.down();
    await page.mouse.move(640, 480, {steps: 6});
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await page.keyboard.up('z');
    await settle();
    await rest(page);
    const fitted = parseInt(await zoomLabel(page), 10);
    if (!(fitted > out)) throw new Error(`a drag did not zoom to its rectangle: ${out}% -> ${fitted}%`);
    await checkpoint('zoomed');
  }
};
