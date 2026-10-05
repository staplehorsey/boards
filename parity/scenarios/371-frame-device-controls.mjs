import {tool, rest} from '../lib/ui.mjs';
// A selected phone frame's bar toggles its status bar and keyboard and turns
// it to landscape (where the phone's status bar and keyboard are out).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(900, 600);
    await page.keyboard.press('w');
    await settle();
    await tool(page, 'Frames');
    await settle();
    await page.keyboard.press('3');
    await settle();
    await page.mouse.move(500, 120);
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.click(500, 120);
    await settle();
    await page.waitForTimeout(400);
    const bar = page.locator('[data-wc="contextbar"]');
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('bar', {doc: false});
    await bar.locator('[aria-description="Status Bar"]').first().click();
    await settle();
    await bar.locator('[aria-description="Keyboard"]').first().click();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('status-bar-and-keyboard');
    await bar.locator('[aria-description="Landscape"]').first().click();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('landscape');
  }
};
