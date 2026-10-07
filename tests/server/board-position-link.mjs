// "Copy link to board position" in the board's context menu writes the board's address with the
// current view after an @; opening that address shows the same part of the board at the same zoom.
//
//   BOARDS_URL=http://localhost:8161 node tests/server/board-position-link.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

await run('board position link', async browser => {
  const alice = await login(browser, 'LinkAlice');
  const a = alice.page;
  await alice.ctx.grantPermissions(['clipboard-read', 'clipboard-write']);
  const zoomOf = p => p.getByText(/^\d+%$/).first().innerText();
  let link;

  await step('the link carries the view', async () => {
    await a.mouse.move(700, 500);
    await a.keyboard.press('=');
    await waitFor(async () => (await zoomOf(a)) !== '100%', {message: 'zoomed in'});
    await a.mouse.click(900, 700, {button: 'right'});
    await a.getByText('Copy link to board position').click();
    link = await a.evaluate(() => navigator.clipboard.readText());
    assert.match(link, /^https?:\/\/[^/]+\/[^@]+-[1-9A-HJ-NP-Za-km-z]+@[1-9A-HJ-NP-Za-km-z]+$/, link);
  });

  const zoomed = await zoomOf(a);

  await step('opening it shows the same zoom, not the board fitted to its content', async () => {
    await a.goto('about:blank');
    await a.goto(link);
    await a.getByText(/^\d+%$/).first().waitFor();
    await waitFor(async () => (await zoomOf(a)) === zoomed, {message: `zoom ${zoomed} after opening the link`});
  });
});
