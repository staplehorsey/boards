import {strict as assert} from 'node:assert';
// A task's full-screen page has the text size and width of its own (kept in the
// user's settings under [:task :full-screen]): mod - steps the size down to the
// smallest, then widens the column; mod = takes it back. The page is as wide as
// the column and the margins round it.
// Built from the original's code (task.state.text-options.full-screen); the
// offline reference never shows it.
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
    const width = () => page.evaluate(() => document.querySelector('[data-wc=task-view] > div').getBoundingClientRect().width);
    assert.equal(await width(), 800, 'the page is as wide as the narrow column and its margins');
    for (let i = 0; i < 3; i++) { await page.keyboard.press('ControlOrMeta+-'); await settle(); }
    assert.ok(await width() > 1000, 'the smallest size, then the wide column (as wide as the page has room for)');
    for (let i = 0; i < 4; i++) { await page.keyboard.press('ControlOrMeta+='); await settle(); }
    assert.equal(await width(), 800, 'larger again: the medium and large sizes, then the narrow column');
  }
};
