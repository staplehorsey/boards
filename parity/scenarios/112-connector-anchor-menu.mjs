import {drag, drawWith, rest} from '../lib/ui.mjs';
// With a waypoint selected, the context menu offers Remove anchor, which
// takes the waypoint out.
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
    await page.mouse.click(760, 430, {button: 'right'});
    await settle();
    await page.waitForTimeout(300);
    await checkpoint('menu', {doc: false});
    await page.getByRole('menuitem').filter({hasText: /^Remove anchor/}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('removed');
  }
};
