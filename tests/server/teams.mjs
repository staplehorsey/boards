// Teams: the team home (a board in the team's section it opens on), the
// default member role (viewers read, editors change; for people outside an
// open team too), team roles, leaving a team, and the All teams list with
// search and Join.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/teams.mjs
//
// Needs a server with DEV_AUTH=1.
import {BASE, assert, ready, run, step, waitFor, choose} from './lib.mjs';
import {boardWrite, join, rejects, user} from './lib-api.mjs';

async function open(browser, who, path) {
  const page = await (await browser.newContext({viewport: {width: 1300, height: 900}})).newPage();
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who.email)}&name=${who.name}&next=${encodeURIComponent(path)}`);
  await ready(page);
  return page;
}

async function teamsTab(page) {
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
  for (let attempt = 0; attempt < 4 && !(await dialog.isVisible()); attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.keyboard.type('Go to Teams');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await dialog.waitFor({timeout: 5000}).catch(() => {});
  }
  return dialog;
}

await run('teams', async browser => {
  const owner = user('TmOwner'), bob = user('TmBob'), carl = user('TmCarl'), dan = user('TmDan');
  const w = await owner.workspace('Teamwork');
  for (const u of [bob, carl, dan]) await join(owner, w, u, 'member');
  const id = async who => (await who.call('account.get-user'))['user-id'];
  const {'team-id': team, 'section-id': section} = await owner.call('team.create', {'workspace-id': w, name: 'Design'});
  const other = await owner.call('team.create', {'workspace-id': w, name: 'Marketing'});
  await owner.call('team.add-members', {'team-id': team, 'user-ids': [await id(bob)]});
  const home = boardWrite({parent: section, title: 'Design home'});
  const loose = boardWrite({title: 'Elsewhere'});
  await owner.write(w, [home.item, loose.item]);
  const teamOf = async (who, t = team) => (await who.call('team.get-workspace-teams', {'workspace-id': w})).find(x => x['team-id'] === t);

  await step('the team home is a board in its section; team admins set it', async () => {
    await rejects(owner.call('team.update', {'team-id': team, 'home-item-id': loose.id}), 400);
    await rejects(bob.call('team.update', {'team-id': team, 'home-item-id': home.id}), 403);
    await owner.call('team.update', {'team-id': team, 'home-item-id': home.id});
    assert.equal((await teamOf(bob))['home-item-id'], home.id);
  });

  await step('default member role viewer: outsiders and new joiners read, team editors write', async () => {
    const edit = (who, title) => who.write(w, [{...home.item, title, data: home.item.data}]);
    await edit(carl, 'By Carl');
    await owner.call('team.update', {'team-id': team, 'default-role': 'viewer'});
    assert.equal((await teamOf(carl))['default-role'], 'viewer');
    await rejects(edit(carl, 'Carl again'), 403);
    await rejects(carl.write(w, [boardWrite({parent: section, title: 'New by Carl'}).item]), 403);
    await carl.call('team.join', {'team-id': team});
    assert.equal((await teamOf(carl)).role, 'viewer');
    await rejects(edit(carl, 'Carl as viewer'), 403);
    await edit(bob, 'By Bob');         // a team editor
    await edit(owner, 'By the owner'); // a workspace admin
    await owner.call('team.update-member', {'team-id': team, 'user-id': await id(carl), role: 'editor'});
    await edit(carl, 'Carl as editor');
    // Another team stays open to everyone.
    await dan.write(w, [boardWrite({parent: other['section-id'], title: 'Dan writes'}).item]);
  });

  await step('leaving a team; its last admin hands over first', async () => {
    await rejects(owner.call('team.remove-member', {'team-id': team, 'user-id': await id(owner)}), 409);
    await owner.call('team.update-member', {'team-id': team, 'user-id': await id(bob), role: 'admin'});
    await owner.call('team.remove-member', {'team-id': team, 'user-id': await id(owner)});
    assert.equal((await teamOf(owner))['member?'], false);
  });

  await step('the team page: Home opens the team home, Leave team leaves', async () => {
    const page = await open(browser, bob, `/?workspace=${w}&item=${section}`);
    await page.locator('[data-wc=team-home]').waitFor();
    await page.locator('[data-wc=team-home]').click();
    await waitFor(() => page.evaluate(id => window.__boards.selectedId() === id, home.id), {message: 'the home board open'});
    const carlPage = await open(browser, carl, `/?workspace=${w}&item=${section}`);
    await carlPage.locator('[data-wc=leave-team]').click();
    await waitFor(async () => (await teamOf(carl))['member?'] === false, {message: 'Carl left'});
    await carlPage.locator('[data-wc=join-team]').waitFor();
  });

  await step('All teams: search, Join, and the team settings', async () => {
    const page = await open(browser, dan, `/?workspace=${w}`);
    const dialog = await teamsTab(page);
    await dialog.getByRole('heading', {name: 'All teams (2)'}).waitFor();
    await dialog.getByLabel('Search teams').fill('mark');
    await waitFor(async () => (await dialog.locator('[data-wc=team-row]').count()) === 1, {message: 'one team shown'});
    await dialog.getByLabel('Search teams').fill('');
    await dialog.getByRole('button', {name: 'Join Design'}).click();
    await waitFor(async () => (await teamOf(dan))['member?'] === true, {message: 'Dan joined'});
    assert.equal((await teamOf(dan)).role, 'viewer', 'joined with the default role');
    // A team admin sees the home and default role settings.
    const bobPage = await open(browser, bob, `/?workspace=${w}`);
    const bobDialog = await teamsTab(bobPage);
    await bobDialog.getByRole('button', {name: 'Manage'}).first().click();
    const detail = bobDialog.locator('[aria-label="Team Design"]');
    await detail.locator('[data-wc=team-home-setting]').getByText('Opens on Design home').waitFor();
    await choose(detail.getByLabel('Default member role'), 'editor');
    await waitFor(async () => (await teamOf(dan))['default-role'] === 'editor', {message: 'default editor'});
    await detail.getByRole('button', {name: 'Remove as team home'}).click();
    await waitFor(async () => (await teamOf(dan))['home-item-id'] === null, {message: 'no home'});
  });
});
