import {drag, drawWith, rest} from '../lib/ui.mjs';
// Dragging the handle halfway along a selected straight connector adds a
// waypoint there and the line curves through it; dragging the waypoint moves
// it, and a double click on it removes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 550], [950, 620]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await page.keyboard.press('c');
    await settle();
    await drag(page, [550, 435], [900, 585]);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(725, 510);
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await drag(page, [725, 510], [760, 430], 6);
    await settle();
    await rest(page);
    await checkpoint('waypoint');
    await drag(page, [760, 430], [700, 300], 10);
    await settle();
    await rest(page);
    await checkpoint('moved');
    await page.mouse.dblclick(700, 300);
    await settle();
    await rest(page);
    await checkpoint('removed');
  }
};
