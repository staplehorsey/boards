import {drawWith, rest} from '../lib/ui.mjs';
// A shape placed inside an oval joins it; one in the corner of the oval's box,
// outside the oval itself, does not.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [800, 520]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(700, 410);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Change shape"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] .us-1599eff6 > div').nth(2).click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [680, 440], [720, 470]);
    await drawWith(page, settle, 'Diagram shapes', [604, 404], [628, 420]);
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('placed');
  }
};
