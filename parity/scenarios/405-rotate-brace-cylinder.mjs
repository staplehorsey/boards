import {rest} from '../lib/ui.mjs';
// The rotate button turns a bracket and a cylinder: the shape, its text
// padding and its hit outline follow the angle.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('b');
    await settle();
    await page.mouse.move(500, 400);
    await page.mouse.down();
    await page.mouse.move(640, 560, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.keyboard.type('Brace');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Rotate"]').first().click({timeout: 3000});
    await settle();
    await rest(page);
    await checkpoint('brace-90', {doc: false});
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Rotate"]').first().click({timeout: 3000});
    await settle();
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Rotate"]').first().click({timeout: 3000});
    await settle();
    await rest(page);
    await checkpoint('brace-270');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('y');
    await settle();
    await page.mouse.move(800, 400);
    await page.mouse.down();
    await page.mouse.move(960, 520, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.keyboard.type('Cylinder');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Rotate"]').first().click({timeout: 3000});
    await settle();
    await rest(page);
    await checkpoint('cylinder-90');
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Rotate"]').first().click({timeout: 3000});
    await settle();
    await rest(page);
    await checkpoint('cylinder-180');
  }
};
