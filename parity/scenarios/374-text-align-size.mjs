import {tool, rest} from '../lib/ui.mjs';
// A text object's bar sets its alignment and font size, which the text draws
// with: two lines of different length, centered and then right aligned, at a
// larger size.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Text');
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Hello');
    await page.keyboard.press('Shift+Enter');
    await page.keyboard.type('Hello wide world');
    await page.keyboard.press('Escape');
    await settle();
    await page.waitForTimeout(400);
    const bar = page.locator('[data-wc="contextbar"]');
    await bar.locator('[data-wc="ctx-bar-align-center"]').first().click();
    await settle();
    await page.mouse.move(900, 800);
    await rest(page);
    await checkpoint('centered');
    await bar.locator('[data-wc="ctx-bar-align-right"]').first().click();
    await settle();
    await page.mouse.move(900, 800);
    await rest(page);
    await checkpoint('right');
    await bar.locator('[aria-description="Increase text size"]').first().click();
    await settle();
    await bar.locator('[aria-description="Increase text size"]').first().click();
    await settle();
    await page.mouse.move(900, 800);
    await rest(page);
    await checkpoint('right-larger');
  }
};
