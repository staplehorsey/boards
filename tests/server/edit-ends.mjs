// An object's edit ends when its editor goes for good, found by parity/fuzz.mjs in server mode:
// - someone else deletes the object being typed in (server-board-2015);
// - the typist opens the inbox, which leaves the board (server-board-2013).
// Otherwise the edit stayed marked with no editor (and collaborators were told it went on).
//
//   BOARDS_URL=http://localhost:8906 node tests/server/edit-ends.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

await run('edit-ends', async browser => {
  const a = await login(browser, 'Typist');
  const b = await login(browser, 'Typist');
  let id;
  await step('Alice places a sticky and types in it', async () => {
    await a.page.locator('[aria-description="Sticky note"]').first().click();
    await a.page.mouse.click(700, 400);
    // Typing goes in once the placed note's editor is there.
    await a.page.waitForSelector('[id^="content-board-"]');
    await a.page.keyboard.type('mine');
    await waitFor(() => a.page.evaluate(() => !window.__boards.saving()), {message: 'saved'});
    id = await a.page.evaluate(() => window.__boards.objects().find(o => o.type === 'simple-note' && !o.deleted)?.id);
    assert.ok(id, 'the sticky');
    assert.ok(await a.page.evaluate(id => !!document.querySelector(`[id^="content-board-${id}"]`), id), 'Alice is editing it');
  });
  await step('Bob deletes it', async () => {
    await waitFor(() => b.page.evaluate(id => window.__boards.objects().some(o => o.id === id && o.text === 'mine'), id), {message: 'Bob has the sticky'});
    // Bob selects it by its place on his screen and presses Delete.
    await b.page.mouse.click(760, 460);
    await b.page.keyboard.press('Delete');
    await waitFor(() => b.page.evaluate(id => window.__boards.objects().find(o => o.id === id)?.deleted, id), {message: 'deleted for Bob'});
  });
  await step("Alice's edit ends", async () => {
    await waitFor(() => a.page.evaluate(id => window.__boards.objects().find(o => o.id === id)?.deleted, id), {message: 'deleted for Alice'});
    await waitFor(() => a.page.evaluate(id => !document.querySelector(`[id^="content-board-${id}"]`), id), {message: "Alice's editor closed"});
    await waitFor(() => a.page.evaluate(() => window.__boards.editing() == null), {message: "Alice's edit ended"});
  });
  await step('opening the inbox ends an edit', async () => {
    await a.page.keyboard.press('Escape');
    await a.page.locator('[aria-description="Sticky note"]').first().click();
    await a.page.mouse.click(500, 300);
    await a.page.waitForSelector('[id^="content-board-"]');
    await a.page.keyboard.type('inbox');
    assert.ok(await a.page.evaluate(() => window.__boards.editing()), 'editing');
    await a.page.getByText('Inbox', {exact: true}).first().click();
    await waitFor(() => a.page.evaluate(() => window.__boards.editing() == null), {message: 'the edit ended'});
  });
});
