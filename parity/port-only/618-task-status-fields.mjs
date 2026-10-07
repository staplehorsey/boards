import {strict as assert} from 'node:assert';
import {dispatch, findItem} from '../lib/items.mjs';
// The custom fields of a task: Status (six options, new tasks start at Early
// ideas), Lead and Member, with Edit options. They show once the task's
// container has a field config (the server writes the default one into the
// containers it makes; offline the page has none, as in the original run
// offline). A task keeps its values under :fields, by field id.
// Built from the original's code (task.state: task-config, set-field,
// upsert-select-option, field-counts; the default config at main.js:505646);
// the offline reference never shows it.
const STATUS = '6249b236-8200-49e9-ace8-482195362bd0';
const LEAD = '67b6d8fd-b431-4753-a567-e85a6438fe99';
const MEMBER = '95f49438-78fe-4830-90ff-5341201ee47d';
const DONE = '9661fe55-235e-4e9f-b096-64344584cd52';
export default {
  async run({page, settle, checkpoint}) {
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
    const field = name => page.locator(`[data-wc=task-field][data-field=${name}]`);
    assert.equal(await page.locator('[data-wc=task-field]').count(), 0, 'no fields without a config');

    const task = await findItem(page, ':task');
    await dispatch(page, 'task.state.fields/use-default-config', task['parent-id']);
    await settle();
    assert.equal(await page.locator('[data-wc=task-field]').count(), 3, 'Status, Lead and Member');
    assert.equal(await field('Status').getByRole('button').first().innerText(), 'Early ideas', 'a new task starts at Early ideas');

    // Choosing a status keeps the option's id under :fields.
    await field('Status').getByRole('button').first().click();
    await settle();
    const options = await page.getByRole('menuitemradio').allInnerTexts();
    assert.deepEqual(options.map(t => t.trim().split('\n')[0]), ['Early ideas', 'Being written', 'Ready to build', 'Active', 'Done', 'Cancelled']);
    await checkpoint('status-menu');
    await page.getByRole('menuitemradio', {name: 'Done'}).click();
    await settle();
    assert.equal(await field('Status').getByRole('button').first().innerText(), 'Done');
    assert.equal((await findItem(page, ':task'))['data'].fields[STATUS], DONE);

    // Edit options: add one, rename it, take it off.
    await field('Status').getByRole('button').first().click();
    await page.getByRole('menuitem', {name: 'Edit options'}).click();
    await page.getByPlaceholder('Add option…').fill('Blocked');
    await page.keyboard.press('Enter');
    await settle();
    const container = async () => (await findItem(page, ':task-container'))['data'].config.fields[STATUS];
    assert.equal(Object.keys((await container()).options).length, 7);
    const input = page.getByLabel('Option Blocked', {exact: true});
    await input.fill('On hold');
    await input.blur();
    await settle();
    assert.ok(Object.values((await container()).options).some(o => o.label.text === 'On hold'), 'renamed');
    await page.getByRole('button', {name: 'Remove option On hold'}).click();
    await settle();
    assert.equal(Object.keys((await container()).options).length, 6, 'removed');
    await page.getByRole('menuitem', {name: 'Done editing'}).click();
    await page.mouse.click(60, 60);

    // Person fields: Lead takes one person, Member any number.
    await field('Lead').getByRole('button').first().click();
    await page.getByRole('menuitemradio', {name: 'Local user'}).click();
    await settle();
    assert.equal(await field('Lead').getByRole('button').first().innerText(), 'Local user');
    assert.ok((await findItem(page, ':task'))['data'].fields[LEAD], 'the lead is kept');
    await field('Member').getByRole('button').first().click();
    await page.getByRole('menuitemradio', {name: 'Local user'}).click();
    await settle();
    assert.equal((await findItem(page, ':task'))['data'].fields[MEMBER].length, 1);
    await page.getByRole('menuitemradio', {name: 'Local user'}).click();
    await settle();
    assert.equal((await findItem(page, ':task'))['data'].fields?.[MEMBER], undefined, 'the last member taken off');
  }
};
