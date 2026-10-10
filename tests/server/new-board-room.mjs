// A board made a moment ago and opened at once: its room was asked for before the write that made
// it was committed, the server couldn't open it, and the client never asked again. So of what
// others did on it, only the first change was ever heard: Alice saw "re" of Bob's "remote" for good
// (found by parity/fuzz.mjs in server mode, server-board-22). The client asks again for a room the
// server didn't open.
//
//   BOARDS_URL=http://localhost:8906 node tests/server/new-board-room.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

const texts = page => page.evaluate(() => window.__boards.objects().filter(o => !o.deleted).map(o => o.text).sort().join(' | '));

await run('new-board-room', async browser => {
  const a = await login(browser, 'Roomer');
  const b = await login(browser, 'Roomer');
  for (const kind of ['Tabbed folder', 'Board']) {
    await step(`a new ${kind.toLowerCase()}: everything typed on it elsewhere arrives`, async () => {
      const before = await a.page.evaluate(() => window.__boards.selectedId());
      await a.page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
      await a.page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
      await a.page.getByText(kind, {exact: true}).first().click();
      await a.page.waitForFunction(id => window.__boards.selectedId() !== id, before);
      // Bob opens it as soon as he has its link.
      const id = await a.page.evaluate(() => window.__boards.selectedId());
      const url = await a.page.evaluate(() => window.__boards.selectedUrl());
      await b.page.goto(url);
      await b.page.waitForFunction(id => window.__boards?.connected() && window.__boards.selectedId() === id, id, {timeout: 20000});
      await b.page.locator('[aria-description="Sticky note"]').first().click();
      await b.page.mouse.click(700, 400);
      await b.page.keyboard.type('remote', {delay: 15});
      await b.page.keyboard.press('Escape');
      await b.page.keyboard.press('Escape');
      await waitFor(() => b.page.evaluate(() => !window.__boards.saving()), {message: 'Bob saved'});
      await waitFor(async () => (await texts(a.page)).includes('remote'), {message: `Alice sees all of Bob's typing (she has ${JSON.stringify(await texts(a.page))})`});
      assert.equal(await texts(a.page), await texts(b.page));
    });
  }
});
