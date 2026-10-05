import {tool, rest} from '../lib/ui.mjs';
// A sticky's style saved as the default (defmod-shift-d) colors the sticky
// tool and the next sticky placed.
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
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] [aria-label="Blue"]').first().click();
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+D');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('saved');
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('placed');
  }
};
