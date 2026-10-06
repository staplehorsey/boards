// Custom emojis in the app: the workspace settings' Custom emojis tab adds,
// lists and deletes them, and another member's open page hears of it.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/emojis-ui.mjs
import {assert, email, login, run, step, waitFor} from './lib.mjs';
import {tinyPng} from './lib-api.mjs';

const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});

async function openEmojis(page) {
  await page.getByRole('button', {name: 'Workspace menu'}).click();
  await page.getByRole('menuitem', {name: 'Settings'}).click();
  await dialog(page).getByRole('tab', {name: 'Custom emojis'}).click();
}

await run('custom emojis UI', async browser => {
  const alice = await login(browser, 'EmojiUiAlice');
  const {page} = alice;

  await step('the tab is empty at first', async () => {
    await openEmojis(page);
    await dialog(page).getByText('No custom emojis yet.').waitFor();
  });

  await step('a picture and a name add an emoji', async () => {
    await dialog(page).getByLabel('Emoji picture').setInputFiles({name: 'Party Parrot.png', mimeType: 'image/png', buffer: tinyPng});
    // The name is taken from the file's.
    await waitFor(async () => (await dialog(page).getByLabel('Emoji name').inputValue()) === 'party-parrot', {message: 'the name from the file'});
    await dialog(page).getByLabel('Emoji name').fill('Bad Name!');
    await waitFor(() => dialog(page).getByRole('button', {name: 'Add emoji'}).isDisabled(), {message: 'a disabled button'});
    await dialog(page).getByLabel('Emoji name').fill('party-parrot');
    await dialog(page).getByRole('button', {name: 'Add emoji'}).click();
    await dialog(page).getByText(':party-parrot:', {exact: true}).waitFor();
    const img = dialog(page).getByRole('img', {name: ':party-parrot:'});
    await waitFor(() => img.evaluate(i => i.complete && i.naturalWidth > 0), {message: 'the picture'});
  });

  await step('the same name is refused with the server\'s message', async () => {
    await dialog(page).getByLabel('Emoji picture').setInputFiles({name: 'again.png', mimeType: 'image/png', buffer: tinyPng});
    await dialog(page).getByLabel('Emoji name').fill('party-parrot');
    await dialog(page).getByRole('button', {name: 'Add emoji'}).click();
    await dialog(page).getByRole('alert').getByText(/already an emoji named :party-parrot:/).waitFor();
  });

  await step('a member sees it, and a deletion reaches them live', async () => {
    const {'invite-url': url} = await page.evaluate(async addr => {
      const w = window.__boards.workspaceId();
      const r = await fetch('/api/workspace.invite', {method: 'POST', headers: {'content-type': 'application/json'},
        body: JSON.stringify({params: {'workspace-id': w, email: addr, role: 'member'}})});
      return r.json();
    }, email('EmojiUiBob'));
    const bob = await login(browser, 'EmojiUiBob', new URL(url).pathname);
    await openEmojis(bob.page);
    await dialog(bob.page).getByText(':party-parrot:', {exact: true}).waitFor();
    // Alice deletes it: Bob's list follows without a reload.
    await dialog(page).getByRole('button', {name: 'Delete :party-parrot:'}).click();
    await dialog(page).getByText('No custom emojis yet.').waitFor();
    await dialog(bob.page).getByText('No custom emojis yet.').waitFor();
    await bob.ctx.close();
  });
});
