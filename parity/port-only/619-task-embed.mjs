import {strict as assert} from 'node:assert';
import {dispatch, findItem, readItems} from '../lib/items.mjs';
// A task link pasted into a doc embeds the task ("Embedded task from" and
// its board, the title, the status); pasted on another board it is a card of
// the same task there, with the same line over it. The task's page lists
// where it is shown ("Referenced in").
// Built from the original's code (the embedded task view, task.state.index);
// the offline reference never shows it.
export default {
  fixture: 'basic',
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
    const href = await page.locator('[aria-description="Get link"]').first().getAttribute('href');
    const link = new URL(href, page.url()).href;
    const task = await findItem(page, ':task');
    assert.equal(await page.locator('[data-wc=task-references]').count(), 0, 'shown nowhere else yet');

    // Into a doc: an empty paragraph becomes the embed.
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Plans');
    await page.keyboard.press('Enter');
    await settle();
    await page.evaluate(text => navigator.clipboard.writeText(text), link);
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    const embed = page.locator('[data-wc=task-embed]');
    await embed.waitFor();
    assert.match(await embed.innerText(), /Embedded task from\s*\S+/);
    assert.match(await embed.innerText(), /Write the plan/);
    assert.ok((await embed.locator('a').first().getAttribute('href')).endsWith(href.split('/').pop()), 'the title opens the task: ' + (await embed.locator('a').first().getAttribute('href')) + ' vs ' + href);
    await checkpoint('doc-embed');

    // The task's page says where it is shown.
    await embed.locator('a').first().click();
    await settle();
    const references = page.locator('[data-wc=task-references]');
    await references.waitFor();
    assert.match(await references.innerText(), /Referenced in\s*Plans/);

    // Pasted on a board of its own: a card of the same task, said to be embedded.
    await dispatch(page, 'app.boot/create-board', 'Second board');
    await settle();
    await page.mouse.click(700, 500);
    await page.evaluate(text => navigator.clipboard.writeText(text), link);
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    const cards = (await readItems(page)).filter(i => i['item-type'] === ':object' && i.data['object-type'] === ':task');
    const embedded = cards.find(c => c.data['task-ref']['item-id'] === task['item-id'] && c['parent-id'] !== task['parent-id'] && c.data['task-container-ref']['parent-id'] !== c['parent-id']);
    assert.ok(embedded, 'a card of the same task on the second board');
    const n = (await readItems(page)).filter(i => i['item-type'] === ':task').length;
    assert.ok(n === 1, 'the card did not make a task of its own: ' + n);
    await checkpoint('board-embed');
  }
};
