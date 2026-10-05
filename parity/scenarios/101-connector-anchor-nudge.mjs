import {drag, drawWith, rest} from '../lib/ui.mjs';
// Arrow keys move a selected connector anchor: an attached end slides within
// its object, a waypoint moves; shift moves further.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    await page.mouse.move(900, 435);
    await settle();
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await page.keyboard.press('ArrowDown');
    await settle();
    await page.keyboard.press('ArrowDown');
    await settle();
    await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('end-moved');
    await page.keyboard.press('Escape');
    await settle();
    await page.waitForTimeout(500);
    // A straight connector with a waypoint.
    await drawWith(page, settle, 'Diagram shapes', [500, 650], [600, 720]);
    await drawWith(page, settle, 'Diagram shapes', [850, 650], [950, 720]);
    await page.mouse.move(700, 900);
    await page.keyboard.press('c');
    await settle();
    await page.keyboard.press('c');
    await settle();
    await drag(page, [550, 685], [900, 685]);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(725, 685);
    await settle();
    await page.waitForTimeout(400);
    await drag(page, [725, 685], [725, 760], 6);
    await settle();
    await page.keyboard.press('ArrowUp');
    await settle();
    await page.keyboard.press('ArrowRight');
    await settle();
    await page.mouse.move(300, 950);
    await rest(page);
    await checkpoint('waypoint-moved');
  }
};
