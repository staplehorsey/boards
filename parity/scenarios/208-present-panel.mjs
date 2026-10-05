import {drawWith, rest} from '../lib/ui.mjs';
// The present panel: the titlebar's Present button opens it listing the
// board's two sections, hovering a row outlines its section and clicking it
// zooms there; the panel's Present button presents the sections as slides,
// the right arrow goes to the next one, and escape stops, reopening the panel.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [300, 300], [600, 520]);
    await drawWith(page, settle, 'Section', [800, 300], [1100, 600]);
    await page.mouse.click(700, 800);
    await settle();
    await page.locator('button[aria-label="Present"][aria-expanded]').click();
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.getByText('untitled', {exact: true}).first().hover();
    await settle();
    await checkpoint('hover', {doc: false});
    await page.getByText('untitled', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('navigated');
    await page.locator('button:not([aria-expanded])').filter({hasText: /^Present$/}).click();
    await settle();
    await rest(page);
    await checkpoint('presenting', {doc: false});
    await page.keyboard.press('ArrowRight');
    await settle();
    await rest(page);
    await checkpoint('next', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('stopped', {doc: false});
  }
};
