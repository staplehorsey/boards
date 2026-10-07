import {strict as assert} from 'node:assert';
import {place, rest} from '../lib/ui.mjs';
import {enableTemplateSidebar} from '../lib/templates.mjs';
// From template... in the create-new modal makes a new board of a template: it has the
// template's objects, is marked as made from a template (so the templates sidebar,
// even switched on, stays away) and is the board that opens.
const info = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const db = c.deref(flow.app_db), id = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
  const live = c.count(c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')) && !c.get(o, kw('deleted')), items));
  const item = flow.sub(db, c.keyword('items.state', 'item'), id);
  return {id: String(id), live, fromTemplate: c.get_in(item, c.vector(kw('data'), kw('created-from-template?'))) === true,
          template: !!c.get_in(item, c.vector(kw('data'), kw('template?')))};
});

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 300, 'First');
    await place(page, settle, 'Sticky note', 900, 500, 'Second');
    const source = (await info(page)).id;
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      flow.dispatch_sync(c.keyword('template.state', 'save-as-template'), flow.sub(c.deref(flow.app_db), c.keyword('items.state.select', 'item-id')));
    });
    await settle();
    await enableTemplateSidebar(page, 'next');

    await page.keyboard.press('Control+Alt+n');
    await settle();
    await page.keyboard.press('t');
    await settle();
    const cards = page.locator('[data-wc=item-card]');
    await cards.first().waitFor();
    assert.equal(await cards.count(), 1);
    await cards.first().hover({position: {x: 20, y: 10}});
    await rest(page);
    await page.getByRole('button', {name: 'Use', exact: true}).click({force: true});
    await settle();
    await rest(page);
    const made = await info(page);
    assert.notEqual(made.id, source, 'a new board is open');
    assert.equal(made.live, 2, 'it has the template objects');
    assert.ok(made.fromTemplate, 'it is marked as made from a template');
    assert.ok(!made.template, 'it is not itself a template');
    assert.equal(await page.getByText('Start with a template').count(), 0, 'no templates sidebar');
    await checkpoint('new-board', {doc: false});
  }
};
