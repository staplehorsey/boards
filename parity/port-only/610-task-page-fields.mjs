import {strict as assert} from 'node:assert';
import {rest} from '../lib/ui.mjs';
import {findItem} from '../lib/items.mjs';
// The page of a card: tags to add and take off, a description in the rich
// editor whose checklist the card shows the progress of, and Delete task,
// which asks to confirm and then says the task has been deleted, with Restore.
// Original: the task view and its fields (P3g, the deleted banner).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('Shift+C');
    await settle();
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Hello');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(700, 420);
    await settle();
    await page.locator('[aria-description="Expand card"]').first().click();
    await settle();
    await rest(page);
    const refOf = async () => (await findItem(page, ':object', i => i.data['object-type'] === ':task')).data['task-ref'];

    const tags = page.getByPlaceholder('Add tag…');
    for (const t of ['bug', 'ui']) {
      await tags.click();
      await page.keyboard.type(t);
      await page.keyboard.press('Enter');
    }
    await settle();
    assert.deepEqual((await refOf()).tags.map(t => t.label), ['bug', 'ui']);
    await page.getByRole('button', {name: 'Remove tag bug'}).click();
    await settle();
    assert.deepEqual((await refOf()).tags.map(t => t.label), ['ui']);

    await page.locator('[data-wc=task-description]').click();
    await page.waitForTimeout(500);
    await page.keyboard.type('_ one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('two');
    await page.mouse.click(300, 200);
    await settle();
    const ref = await refOf();
    assert.equal(ref['description?'], true);
    assert.equal(ref.completion.total, 2);
    assert.equal(ref.completion.done, 0);
    await page.mouse.move(1100, 800);
    await rest(page);
    await checkpoint('filled', {doc: false});

    // Delete task asks first; the page then says it, and Restore undoes it.
    await page.locator('[aria-description="Delete task"]').first().click();
    await settle();
    await checkpoint('confirm', {doc: false});
    await page.getByRole('button', {name: 'Confirm delete'}).click();
    await settle();
    assert.ok(await page.getByText('This task has been deleted').count(), 'the banner');
    assert.equal((await findItem(page, ':task')).deleted != null, true);
    await page.mouse.move(1100, 800);
    await rest(page);
    await checkpoint('deleted', {doc: false});
    await page.getByRole('button', {name: 'Restore'}).click();
    await settle();
    assert.equal(await page.getByText('This task has been deleted').count(), 0, 'the banner is gone');
    assert.ok(!(await findItem(page, ':task')).deleted);
    await page.mouse.move(1100, 800);
    await rest(page);
    await checkpoint('restored', {doc: false});
  }
};
