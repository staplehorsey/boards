import {drawWith, drag, rest} from '../lib/ui.mjs';
// Alt-dragging two connected shapes (without the connector selected).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.click(620, 410);
    await settle();
    await page.keyboard.down('Shift');
    await page.mouse.click(920, 410);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.down('Alt');
    await drag(page, [620, 410], [620, 610]);
    await page.keyboard.up('Alt');
    await settle();
    await rest(page);
    await checkpoint('copied');
  }
};
