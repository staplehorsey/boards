import {rest} from '../lib/ui.mjs';
// b and y pick the bracket and cylinder shape tools; each draws its shape.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('b');
    await settle();
    await page.mouse.move(500, 400);
    await page.mouse.down();
    await page.mouse.move(560, 520, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('y');
    await settle();
    await page.mouse.move(700, 400);
    await page.mouse.down();
    await page.mouse.move(820, 540, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('drawn');
  }
};
