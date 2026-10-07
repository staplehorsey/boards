import {strict as assert} from 'node:assert';
import {place, rest} from '../lib/ui.mjs';
// The template browser over the user's own templates (the original's come from
// the templates service): they are suggested, listed under My boards and All, found
// by a search, shown in a preview of their board that Use template adds to the board
// the browser was opened for.
const live = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const db = c.deref(flow.app_db), board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const items = c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))));
  return c.count(c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')) && !c.get(o, kw('deleted')), items));
});
const saveAsTemplate = (page, title) => page.evaluate(title => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const id = flow.sub(c.deref(flow.app_db), c.keyword('items.state.select', 'item-id'));
  c.apply(flow.dispatch_sync, c.list(c.keyword('items.state.ops', 'update-item'), id, item => c.assoc_in(item, c.vector(kw('data'), kw('title')), title)));
  flow.dispatch_sync(c.keyword('template.state', 'save-as-template'), id);
}, title);
const newBoard = async (page, settle) => {
  await page.keyboard.press('Control+Alt+n');
  await settle();
  await page.keyboard.press('Enter');
  await settle();
  await rest(page);
};

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 300, 'First');
    await place(page, settle, 'Sticky note', 900, 500, 'Second');
    await saveAsTemplate(page, 'Retro board');
    await newBoard(page, settle);
    await place(page, settle, 'Sticky note', 700, 400, 'Plan');
    await saveAsTemplate(page, 'Plan board');
    await newBoard(page, settle);
    assert.equal(await live(page), 0, 'the board is empty');

    await page.locator('#template-browser-tool').click();
    await settle();
    const cards = page.locator('[data-wc=item-card]');
    await cards.first().waitFor();
    assert.equal(await cards.count(), 2, 'both templates are suggested');
    assert.equal(await page.getByRole('heading', {name: /Suggested templates/}).count(), 1);
    for (const name of ['Suggested', 'All', 'My templates']) {
      assert.equal(await page.getByRole('button', {name, exact: true}).count(), 1, name + ' is a choice');
    }
    await cards.first().hover({position: {x: 20, y: 10}});
    await rest(page);
    await checkpoint('suggested', {doc: false});

    await page.getByRole('button', {name: 'All', exact: true}).click();
    await settle();
    assert.equal(await cards.count(), 2, 'All lists them');
    await page.getByRole('button', {name: 'My boards', exact: true}).click();
    await settle();
    assert.equal(await cards.count(), 2, 'so does My boards');
    const search = page.locator('input[placeholder="Search templates"]');
    await search.fill('plan');
    await settle();
    assert.equal(await cards.count(), 1, 'a search finds the one');
    await search.fill('nothing like it');
    await settle();
    assert.equal(await cards.count(), 0);
    await page.locator('button[aria-label="Clear Search"]').click();
    await settle();
    assert.equal(await cards.count(), 2, 'clearing the search brings them back');

    // A click on a card previews the template on a canvas.
    await cards.first().click({position: {x: 20, y: 10}});
    await settle();
    await rest(page);
    await page.locator('[data-wc=template-browser-modal] canvas[data-wc=board-canvas]').waitFor();
    await checkpoint('preview', {doc: false});
    await page.getByRole('button', {name: 'Back', exact: true}).click();
    await settle();
    assert.equal(await cards.count(), 2, 'Back goes to the results');

    // Use adds the template's objects to the board the browser was opened for.
    await cards.first().click({position: {x: 20, y: 10}});
    await settle();
    await page.locator('[data-wc=use-template]').click();
    await settle();
    await rest(page);
    assert.equal(await page.locator('[data-wc=template-browser-modal]').count(), 0, 'the browser closes');
    assert.ok((await live(page)) >= 1, 'the template is on the board: ' + await live(page));
    await checkpoint('used', {doc: false});
    await page.keyboard.press('Control+z');
    await settle();
    assert.equal(await live(page), 0, 'undo takes it off');
  }
};
