// A new doc after its title: Enter leaves the caret in the first paragraph, which shows the Add
// block button and the hint to start writing or type / (the original's block hint, nYf); typing
// takes them away.
import {rest} from '../lib/ui.mjs';

const state = page => page.evaluate(() => {
  const add = document.querySelector('[aria-label="Add block"]');
  const s = getSelection();
  const cursor = document.querySelector('.synthetic-cursor > div');
  return {add: !!(add && add.getBoundingClientRect().width), editing: !!document.activeElement?.isContentEditable,
    collapsed: s.rangeCount ? s.isCollapsed : null, cursor: !!cursor};
});

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await settle();
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await settle();
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.activeElement?.isContentEditable, null, {timeout: 10000});
    await settle();
    await page.keyboard.type('Plan');
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('hint', {doc: false});
    const s = await state(page);
    if (!s.editing || !s.collapsed || !s.cursor) throw new Error('no caret in the first paragraph ' + JSON.stringify(s));
    if (!s.add) throw new Error('no Add block button by the empty first paragraph');
    await page.keyboard.type('Go');
    await settle();
    await rest(page);
    await checkpoint('typed', {doc: false});
    if ((await state(page)).add) throw new Error('the Add block button stays once the paragraph has text');
  }
};
