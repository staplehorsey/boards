import {strict as assert} from 'node:assert';
// Escape closes a card's task page, back to the board: the original's task view is a dialog that
// closes on Escape (:close-on-esc?). Built from the original's code; the offline reference never
// shows the page.
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Write the plan');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Expand card"]').first().click();
    await settle();
    assert.equal(await page.locator('[data-wc=task-view]').count(), 1, 'the task page is open');
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await page.locator('[data-wc=task-view]').count(), 0, 'Escape closed it');
    assert.ok(await page.locator('[data-wc=board-canvas], canvas').count(), 'the board is back');
  }
};
