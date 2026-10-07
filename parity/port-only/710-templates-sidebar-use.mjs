import {strict as assert} from 'node:assert';
import {place, rest} from '../lib/ui.mjs';
import {enableTemplateSidebar, newEmptyBoard} from '../lib/templates.mjs';
// The template sidebar beside a new, empty board lists the user's templates (the
// original's come from the templates service, which has no local copy): Use
// adds a template's objects in the middle of the view, puts the sidebar away
// and remembers the template as the last one used; undo takes the objects off.
// The live objects of the open board (the probe's list has the deleted ones too).
const objects = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const db = c.deref(flow.app_db), board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const items = c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))));
  const live = c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')) && !c.get(o, kw('deleted')), items);
  return c.clj__GT_js(c.mapv(o => c.hash_map(kw('rect'), c.get_in(o, c.vector(kw('data'), kw('rect')))), live));
});
const saveAsTemplate = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
  const id = flow.sub(c.deref(flow.app_db), c.keyword('items.state.select', 'item-id'));
  flow.dispatch_sync(c.keyword('template.state', 'save-as-template'), id);
});

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 300, 'First');
    await place(page, settle, 'Sticky note', 900, 500, 'Second');
    assert.equal((await objects(page)).length, 2);
    await saveAsTemplate(page);
    await settle();


    await enableTemplateSidebar(page, 'next');
    await page.keyboard.press('Control+Alt+n');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    assert.equal((await objects(page)).length, 0, 'the new board is empty');
    const card = page.locator('[data-wc=item-card]');
    await card.first().waitFor();
    assert.equal(await card.count(), 1, 'the template is suggested');
    assert.equal(await page.getByText('Start with a template').count(), 1, 'the sidebar is up');
    await card.first().hover({position: {x: 20, y: 10}});
    await rest(page);
    await checkpoint('card-hover', {doc: false});

    await page.getByRole('button', {name: 'Use', exact: true}).click({force: true});
    await settle();
    await rest(page);
    const added = await objects(page);
    assert.equal(added.length, 2, 'both objects are added');
    const xs = added.flatMap(o => [o.rect.x, o.rect.x + o.rect.width]), ys = added.flatMap(o => [o.rect.y, o.rect.y + o.rect.height]);
    const centre = [(Math.min(...xs) + Math.max(...xs)) / 2, (Math.min(...ys) + Math.max(...ys)) / 2];
    // The view is the browser window less the navbar: its middle, in board coordinates at zoom 1.
    assert.ok(Math.abs(centre[0] - 720) < 320 && Math.abs(centre[1] - 525) < 120, 'in the middle of the view: ' + centre);
    assert.equal(await page.getByText('Start with a template').count(), 0, 'the sidebar is put away');
    await checkpoint('used', {doc: false});

    const recent = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      return c.count(flow.sub(c.deref(flow.app_db), c.keyword('board.sidebar.templates.state', 'recent-template-ids')));
    });
    assert.equal(recent, 1, 'the template is the last one used');

    await page.keyboard.press('Control+z');
    await settle();
    assert.equal((await objects(page)).length, 0, 'undo takes the objects off (' + (await objects(page)).length + ' left)');
  }
};
