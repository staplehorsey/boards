import {strict as assert} from 'node:assert';
import {rest} from '../lib/ui.mjs';
import {dispatch, findItem} from '../lib/items.mjs';
// A card's footer shows its task's badges in a row, as the original draws them:
// the comments bubble (a number when some are unread), the bell of a card the
// user follows, the checklist's progress (a ring, a check when all are done)
// and a chip for each tag. Original: Zxf, glh, gsf, esf.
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
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('plain', {doc: false});

    const task = await findItem(page, ':task');
    const board = await findItem(page, ':file');
    const cardOf = async () => (await findItem(page, ':object', i => i.data['object-type'] === ':task')).data['task-ref'];

    await dispatch(page, 'board.plan.task.state/add-tag', task['item-id'], 'bug');
    await dispatch(page, 'board.plan.task.state/add-tag', task['item-id'], 'ui');
    await settle();
    await rest(page);
    await checkpoint('tags', {doc: false});
    assert.deepEqual((await cardOf()).tags.map(t => t.label), ['bug', 'ui']);

    // A tag already there is not added twice, and a name is found whatever its case.
    await dispatch(page, 'board.plan.task.state/add-tag', task['item-id'], 'BUG');
    assert.equal((await cardOf()).tags.length, 2);

    const blocks = [['a', {tag: ':p', idx: '1', content: ['Notes']}],
                    ['b', {tag: ':checklist', idx: '2', content: ['one'], 'checked?': true}],
                    ['c', {tag: ':checklist', idx: '3', content: ['two']}],
                    ['d', {tag: ':checklist', idx: '4', content: ['three']}]];
    await dispatch(page, 'board.plan.task.state/set-description-blocks', task['item-id'], blocks);
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('progress', {doc: false});
    assert.deepEqual((await cardOf()).completion, {done: 1, total: 3});
    assert.equal((await cardOf())['description?'], true);

    await dispatch(page, 'board.plan.task.state/set-description-blocks', task['item-id'],
                   blocks.map(([id, b]) => [id, b.tag === ':checklist' ? {...b, 'checked?': true} : b]));
    await settle();
    await rest(page);
    await checkpoint('done', {doc: false});
    assert.deepEqual((await cardOf()).completion, {done: 3, total: 3});

    await dispatch(page, 'board.plan.task.state/remove-tag', task['item-id'], (await cardOf()).tags[0]['item-id']);
    await settle();
    assert.deepEqual((await cardOf()).tags.map(t => t.label), ['ui']);

    await dispatch(page, 'board.plan.task.state/start-thread', {'file-id': board['item-id']}, task['item-id'], 'First thought');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('comments', {doc: false});
  }
};
