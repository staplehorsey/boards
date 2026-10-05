import {rest} from '../lib/ui.mjs';
// defmod-shift-u opens the link menu on the selected word; Enter links it
// (drawn faded and underlined, with a hitbox to open it). The bar's Add link
// button opens the same menu.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('see docs');
    await settle();
    for (let i = 0; i < 4; i++) await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+u');
    await settle();
    await checkpoint('menu', {doc: false});
    await page.keyboard.type('example.com');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type(' and');
    await settle();
    for (let i = 0; i < 3; i++) await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    await page.locator('[aria-description="Add link"]').first().click();
    await settle();
    await page.keyboard.type('https://boards.local/x');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
