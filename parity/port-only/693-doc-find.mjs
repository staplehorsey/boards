import {strict as assert} from 'node:assert';
// "Search in this doc…": the popup lists the places of the doc with the words
// typed (also the ones in a collapsed toggle), the page lights them, Enter
// steps to the next and opens the toggle that hides it (only for the search).
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Find');
    await page.keyboard.press('Enter');
    await page.keyboard.type('outside needle');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/');
    await settle();
    await page.keyboard.type('toggle');
    await settle();
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Section');
    await page.keyboard.press('Enter');
    await page.keyboard.press('Tab');
    await page.keyboard.type('inner needle');
    await settle();
    await page.locator('button[aria-description="Collapse"]').first().click();
    await settle();
    assert.equal(await page.locator('[data-wc=page-viewport] [data-block-id]').getByText('inner needle').filter({visible: true}).count(), 0, 'the toggle is collapsed');
    // The search over the doc.
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      const db = c.deref(flow.app_db);
      const doc = c.first(c.filter(i => c.get_in(i, c.vector(c.keyword('data'), c.keyword('title'))) === 'Find', $CLJS.items.state.all_items(db)));
      const id = c.get(doc, c.keyword('item-id'));
      flow.dispatch(c.keyword('search.state.combined-menu', 'open-file-search'), id);
    });
    await settle();
    await page.getByLabel('search text').fill('needle');
    await settle();
    const rows = page.locator('[data-wc=doc-search-result]');
    assert.equal(await rows.count(), 2, 'both places are listed');
    assert.equal(await page.locator('[data-wc=doc-find-current]').count(), 1, 'the one on the page is lit');
    // Enter goes to the second, in the collapsed toggle: it opens.
    await page.getByLabel('search text').press('Enter');
    await settle();
    await page.waitForTimeout(300);
    assert.equal(await page.locator('[data-wc=page-viewport] [data-block-id]').getByText('inner needle').filter({visible: true}).count(), 1, 'the toggle is open for the search');
    assert.equal(await page.locator('[data-wc=doc-find-current]').count(), 1, 'the current match is lit');
    // Closing the search puts the toggle back.
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await page.locator('[data-wc=page-viewport] [data-block-id]').getByText('inner needle').filter({visible: true}).count(), 0, 'collapsed again');
  }
};
