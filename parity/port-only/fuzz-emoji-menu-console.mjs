// Found by parity/fuzz.mjs (docs mode): the emoji menu's rows (":smile" in a doc) set a border by its
// shorthand and its colour apart, so React warned on every move of the selection in the menu.
export default {
  async run({page, checkpoint, settle}) {
    const errors = [];
    page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.activeElement?.closest('[data-wc=page-viewport]'));
    await page.keyboard.type('Emoji menu');
    await page.keyboard.press('Enter');
    await page.keyboard.type(':smile');
    await page.waitForSelector('[role=option][data-group=emoji]');
    // A list key and a selection key while the menu is open (each draws its rows again).
    await page.keyboard.press('ControlOrMeta+Shift+7');
    await settle();
    await page.keyboard.press('Shift+ArrowDown');
    await settle();
    await checkpoint('menu', {doc: false});
    if (errors.length) throw new Error('console errors: ' + errors.join(' | ').slice(0, 300));
  }
};
