// The My boards page keeps its own header (the name in capitals, no team icon, badge, members or star),
// and a library without a server has no Teams in the sidebar. The team sections themselves need a
// server (tests/server/team-sections-ui.mjs); the reference shows the same page.
import assert from 'node:assert/strict';

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByText('My boards', {exact: true}).first().click();
    await settle();
    await page.locator('h1').first().waitFor();
    assert.match(await page.locator('h1').first().innerText(), /my boards/i);
    for (const wc of ['team-badge', 'team-members', 'join-team', 'changeable-team-icon', 'favorite-star', 'teams-section'])
      assert.equal(await page.locator(`[data-wc=${wc}]`).count(), 0, wc);
    await checkpoint('section');
  }
};
