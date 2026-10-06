// The context bar's icon button: pick an icon for the selected shape, change it, remove it.
const docText = page => page.evaluate(() => Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n'));

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1500);
    await page.mouse.move(792, 348);
    await page.mouse.click(792, 348); // Fixture shape
    await settle();
    await page.waitForTimeout(600);
    const add = page.locator('[data-wc=add-icon-option]');
    await add.click();
    await page.waitForTimeout(700);
    await checkpoint('picker', {doc: false});
    await page.keyboard.type('rocket');
    await page.waitForTimeout(900);
    const icons = page.locator('[data-wc=icon-button]');
    if (!(await icons.count())) throw new Error('no icons for "rocket"');
    await icons.first().click();
    await page.waitForTimeout(700);
    if (!(await docText(page)).includes('"rocket"')) throw new Error('the shape did not take the rocket icon');
    await settle();
    await checkpoint('picked');
    // Reopen: the footer offers Remove, which takes the icon off.
    await add.click();
    await page.waitForTimeout(700);
    await checkpoint('reopened', {doc: false});
    const remove = page.getByRole('button', {name: 'Remove', exact: true});
    if (!(await remove.count())) throw new Error('no Remove button in the icon popup');
    await remove.click();
    await page.waitForTimeout(700);
    await checkpoint('removed');
  }
};
