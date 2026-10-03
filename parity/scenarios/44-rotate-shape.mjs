import {drawWith, rest} from '../lib/ui.mjs';
// The shape bar's rotate button turns a triangle a quarter turn.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 450);
    await page.keyboard.press('g');
    await settle();
    await page.mouse.click(700, 450);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.locator('[aria-description="Rotate"]').click();
    await settle();
    await rest(page);
    await checkpoint('rotated');
  }
};
