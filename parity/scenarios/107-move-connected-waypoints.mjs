import {drag, drawWith, rest} from '../lib/ui.mjs';
// Moving both objects a connector joins carries the connector along, its
// waypoints too; moving one end's object re-routes it through them.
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
    await drag(page, [725, 510], [760, 430], 6);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(550, 420);
    await settle();
    await page.keyboard.down('Shift');
    await page.mouse.click(900, 570);
    await page.keyboard.up('Shift');
    await settle();
    await drag(page, [550, 420], [450, 520], 10);
    await settle();
    await page.mouse.move(300, 900);
    await rest(page);
    await checkpoint('both-moved');
    await page.keyboard.press('Escape');
    await settle();
    await drag(page, [800, 670], [800, 720], 10);
    await settle();
    await page.mouse.move(300, 900);
    await rest(page);
    await checkpoint('one-moved');
  }
};
