// Dragging a tab along the row of a tabbed folder reorders its pages.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New tabbed folder'}).click();
    await page.waitForTimeout(1500);
    // The reference's tabbed folder never finishes loading here, so only the port is driven further.
    const add = page.locator('[data-wc=multipage-add-page]');
    if (!(await add.count())) return;
    await add.click();
    await page.locator('[data-wc=multipage-new-tab]').getByText('Board', {exact: true}).click();
    await page.waitForTimeout(800);
    // The new board's tab starts renaming (its input isn't a drag handle); Enter keeps the title.
    await page.keyboard.press('Enter');
    await checkpoint('two-tabs');
    const tabs = page.locator('[data-wc=multipage-tab]');
    const before = await tabs.evaluateAll(els => els.map(e => e.getAttribute('data-item-id')));
    const box = await tabs.nth(1).boundingBox();
    const first = await tabs.nth(0).boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await page.mouse.move(first.x + 4, box.y + box.height / 2, {steps: 8});
    await page.mouse.up();
    await settle();
    await checkpoint('reordered');
    const after = await tabs.evaluateAll(els => els.map(e => e.getAttribute('data-item-id')));
    if (after[0] !== before[1] || after[1] !== before[0]) throw new Error('tabs not swapped: ' + before + ' -> ' + after);
  }
};
