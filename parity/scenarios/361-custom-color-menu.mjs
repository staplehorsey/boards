import {rest} from '../lib/ui.mjs';
// A custom color's context menu offers Edit color and Delete color; Delete
// shows an Undo snackbar, and cancelling a new color's editor removes it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await settle();
    await page.waitForTimeout(1000);
    await page.mouse.move(440, 470);
    await page.waitForTimeout(300);
    await page.mouse.click(440, 470);
    await settle();
    await page.waitForTimeout(400);
    const colorButton = page.locator('[data-wc="contextbar"] [aria-label="color"]').first();
    await colorButton.click();
    await settle();
    await page.locator('[aria-description="Add custom color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] input[data-fancy-input]').first().fill('#2c9d6b');
    await settle();
    await page.getByRole('button', {name: 'Save', exact: true}).click();
    await settle();
    await colorButton.click();
    await settle();
    await page.locator('[aria-label="Custom 1"]').first().click({button: 'right'});
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('menu', {doc: false});
    await page.getByRole('menuitem').filter({hasText: /^Edit color/}).first().click();
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('editing', {doc: false});
    await page.getByRole('button', {name: 'Cancel', exact: true}).click();
    await settle();
    await page.locator('[aria-label="Custom 1"]').first().click({button: 'right'});
    await settle();
    await page.getByRole('menuitem').filter({hasText: /^Delete color/}).first().click();
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('deleted', {doc: false});
  }
};
