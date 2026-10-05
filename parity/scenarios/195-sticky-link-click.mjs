import {rest} from '../lib/ui.mjs';
// Over a link in a sticky the cursor is the pointer and its underline
// darkens; clicking the link of the selected sticky opens it instead of
// editing the text (the :a hitbox's mouse-up, gPf).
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
    await page.keyboard.type('example.com');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1100, 800);
    await settle();
    await page.mouse.click(650, 580);
    await settle();
    await page.mouse.move(670, 500, {steps: 4});
    await page.mouse.move(688, 490, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('hover-link', {doc: false});
    page.context().on('page', p => p.close().catch(() => {}));
    await page.mouse.click(688, 490);
    await settle();
    await rest(page);
    await checkpoint('clicked-link');
  }
};
