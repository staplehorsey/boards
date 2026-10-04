import {drag, rest} from '../lib/ui.mjs';
// The freehand toolbar's color picker menu: pick red, then draw with it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.locator('[aria-description="Color picker"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('menu', {doc: false});
    await page.locator('[id^="context-menu-layer"] [aria-label="Red"]').first().click();
    await settle();
    await drag(page, [500, 500], [800, 650], 24);
    await settle();
    await page.mouse.move(700, 750);
    await rest(page);
    await checkpoint('red-stroke');
  }
};
