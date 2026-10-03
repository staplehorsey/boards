import {drawWith, rest} from '../lib/ui.mjs';
// The shape bar's Change shape picker turns a rectangle into an oval.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 500]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(680, 410);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Change shape"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('picker', {doc: false});
    await page.locator('[data-wc="contextbar"] .us-1599eff6 > div').nth(2).click();
    await settle();
    await rest(page);
    await checkpoint('oval');
  }
};
