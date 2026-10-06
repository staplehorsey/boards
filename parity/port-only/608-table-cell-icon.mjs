import {rest} from '../lib/ui.mjs';
// A table cell's bar gives the selected cell an icon beside its text: on the
// left to begin with, on the right when asked, taken off with Remove.
// Original: the cell bar's icon button (BSi) and the table renderer's icons (Haf).
const docText = page => page.evaluate(() => JSON.stringify(window.__parity.document().data));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('e');
    await settle();
    await page.getByText('Table', {exact: true}).first().click();
    await settle();
    await page.mouse.move(400, 300);
    await settle();
    await page.mouse.down();
    await page.mouse.move(520, 340, {steps: 5});
    await page.mouse.move(701, 441, {steps: 5});
    await page.mouse.up();
    await settle();
    await page.mouse.dblclick(440, 360);
    await settle();
    await page.keyboard.type('Cell');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(450, 360);
    await settle();
    await page.waitForTimeout(500);
    const add = page.locator('[data-wc=add-icon-option]');
    await add.click();
    await page.waitForTimeout(700);
    await page.keyboard.type('rocket');
    await page.waitForTimeout(900);
    const icons = page.locator('[data-wc=icon-button]');
    if (!(await icons.count())) throw new Error('no icons for "rocket"');
    await icons.first().click();
    await page.waitForTimeout(700);
    await settle();
    const doc = await docText(page);
    if (!doc.includes('rocket')) throw new Error('the cell did not take the icon');
    if (!doc.includes('icon-placement')) throw new Error('the cell has no icon placement');
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('left', {doc: false});
    // On the right.
    await page.mouse.click(450, 360);
    await settle();
    await add.click();
    await page.waitForTimeout(700);
    await page.locator('[data-wc=icon-placement-right]').click();
    await page.waitForTimeout(500);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('right', {doc: false});
    // Removed.
    await add.click();
    await page.waitForTimeout(700);
    await page.getByRole('button', {name: 'Remove', exact: true}).click();
    await page.waitForTimeout(500);
    await settle();
    if ((await docText(page)).includes('rocket')) throw new Error('the icon is still in the cell');
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('removed', {doc: false});
  }
};
