import {strict as assert} from 'node:assert';
// The arrow of a toggle list item: a click flips it; with alt the toggles beside
// it follow, with shift the toggles inside it.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Toggles');
    await page.keyboard.press('Enter');
    const toggle = async text => {
      await page.keyboard.type('/');
      await settle();
      await page.keyboard.type('toggle');
      await settle();
      await page.waitForTimeout(300);
      await page.keyboard.press('Enter');
      await settle();
      await page.keyboard.type(text);
      await page.keyboard.press('Enter');
    };
    // A, with A1 inside it, then B beside it.
    await toggle('A');
    await toggle('A1');
    await page.keyboard.press('Shift+Tab');
    await page.keyboard.press('Shift+Tab');
    await toggle('B');
    await settle();
    const arrows = page.locator('[data-wc=page-viewport] button[aria-expanded]');
    const states = async () => (await arrows.evaluateAll(els => els.map(e => e.getAttribute('aria-expanded'))));
    const is = async (expected, why) => { const got = await states(); assert.ok(JSON.stringify(got) === JSON.stringify(expected), `${why}: ${JSON.stringify(got)}`); };
    await is(['true', 'true', 'true'], 'states');
    // Alt: A and B go together.
    await arrows.first().click({modifiers: ['Alt']});
    await settle();
    await is(['false', 'false'], 'A and B collapsed (A1 is hidden)');
    await arrows.first().click({modifiers: ['Alt']});
    await settle();
    await is(['true', 'true', 'true'], 'and expanded again');
    // Shift: A and what is inside it.
    await arrows.first().click({modifiers: ['Shift']});
    await settle();
    await is(['false', 'true'], 'A (with A1) collapsed, B not');
  }
};
