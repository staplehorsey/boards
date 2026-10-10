// The time machine's step keys (, and .), found by parity/fuzz.mjs in server mode (server-doc-3023):
// they ran the step buttons' click with no event, which read its shift ("Cannot read properties of
// undefined (reading 'shiftKey')"). A key steps as its button does.
//
//   BOARDS_URL=http://localhost:8906 node tests/server/time-machine-keys.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

await run('time-machine-keys', async browser => {
  const a = await login(browser, 'Stepper');
  const errors = [];
  a.page.on('pageerror', e => errors.push(String(e.message)));
  await step('a board with changes', async () => {
    await a.page.locator('[aria-description="Sticky note"]').first().click();
    await a.page.mouse.click(700, 400);
    await a.page.waitForSelector('[id^="content-board-"]');
    await a.page.keyboard.type('one');
    await a.page.keyboard.press('Escape');
    await a.page.keyboard.press('Escape');
    await waitFor(() => a.page.evaluate(() => !window.__boards.saving()), {message: 'saved'});
  });
  await step('the time machine open, its steps enabled', async () => {
    await a.page.locator('[aria-description="Time machine"]').click();
    await a.page.locator('[aria-description="Play"]').waitFor();
    await waitFor(async () => !(await a.page.locator('[aria-description="Previous step"]').first().isDisabled())
      || !(await a.page.locator('[aria-description="Next step"]').first().isDisabled()), {message: 'a step to take'});
  });
  await step('the keys step through the changes', async () => {
    for (const key of [',', '.', ',', '.']) {
      await a.page.keyboard.press(key);
      await a.page.evaluate(() => new Promise(r => requestAnimationFrame(() => r())));
    }
    assert.deepEqual(errors, [], 'no page errors');
  });
});
