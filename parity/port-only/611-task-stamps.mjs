import {strict as assert} from 'node:assert';
import {rest} from '../lib/ui.mjs';
import {dispatch, findItem} from '../lib/items.mjs';
// A card whose task was archived or deleted wears a white pill with the word,
// its letters spaced, at its top left, and shows no badges. Deleting a task on
// its page leaves the card as it was until it is refreshed (as the original
// does offline). Original: ssf, with Y8b and yrf.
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
    const task = await findItem(page, ':task');
    const id = task['item-id'];
    await dispatch(page, 'board.plan.task.state/add-tag', id, 'bug');
    await page.mouse.click(1200, 800);
    await rest(page);
    await checkpoint('live', {doc: false});

    const ref = async () => (await findItem(page, ':object', i => i.data['object-type'] === ':task')).data['task-ref'];
    await dispatch(page, 'board.plan.task.state/set-archived', id, true);
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('archived', {doc: false});
    assert.equal((await ref())['archived?'], true);

    await dispatch(page, 'board.plan.task.state/set-archived', id, false);
    await dispatch(page, 'board.plan.task.state/delete-task', id);
    await settle();
    assert.equal((await ref())['deleted?'], false, 'the card keeps what it showed');
    await dispatch(page, 'board.plan.task.state/refresh-card', id);
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('deleted', {doc: false});
    assert.equal((await ref())['deleted?'], true);

    await dispatch(page, 'board.plan.task.state/restore-task', id);
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('restored', {doc: false});
    assert.equal((await ref())['deleted?'], false);
  }
};
