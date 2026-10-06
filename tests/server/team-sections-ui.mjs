// Team sections in the app: the sidebar's Teams with a section per team, the
// team's page (icon picker, favorites star, open or private badge, members,
// Join team), and a private team's boards staying out of non-members' view.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/team-sections-ui.mjs
import {assert, email, login, run, step, waitFor, api} from './lib.mjs';

await run('team sections UI', async browser => {
  const alice = await login(browser, 'TeamUiAlice');
  const a = alice.page;
  const w = await a.evaluate(() => window.__boards.workspaceId());
  const {'invite-url': url} = await api(a, 'workspace.invite', {'workspace-id': w, email: email('TeamUiBob'), role: 'member'});
  const bob = await login(browser, 'TeamUiBob', new URL(url).pathname);
  const b = bob.page;
  const teamsSection = p => p.locator('[data-wc="teams-section"]');
  const teamRow = (p, name) => p.locator('[data-wc="team-section"]').filter({hasText: name});
  let open, secret;

  await step('a workspace without teams has no Teams in the sidebar', async () => {
    assert.equal(await teamsSection(a).count(), 0);
  });

  await step('a team made elsewhere shows at once, with its icon, in the sidebar of everyone', async () => {
    open = (await api(a, 'team.create', {'workspace-id': w, name: 'Design', icon: 'palette', color: 'blue'}))['team-id'];
    await teamsSection(a).waitFor();
    await teamsSection(b).waitFor();
    assert.match(await teamRow(b, 'Design').innerText(), /design/i);
    await teamRow(a, 'Design').locator('[data-wc="team-icon"]').waitFor();
  });

  await step('its page has the name, the badge, the star and the members; the admin can change the icon', async () => {
    await teamRow(a, 'Design').getByText('Design').click();
    await a.locator('h1', {hasText: 'Design'}).waitFor();
    assert.equal(await a.locator('[data-wc="team-badge"]').innerText(), 'OPEN TEAM');
    await a.locator('[data-wc="favorite-star"]').waitFor();
    assert.match(await a.locator('[data-wc="team-members"]').innerText(), /1 member/);
    assert.equal(await a.locator('[data-wc="join-team"]').count(), 0);
    await a.locator('[data-wc="changeable-team-icon"]').click();
    await a.locator('[data-wc="select-icon-popup"]').waitFor();
    await a.locator('[data-wc="icon-color"]').nth(5).click();
    await waitFor(async () => (await api(a, 'team.get-workspace-teams', {'workspace-id': w})).find(t => t['team-id'] === open).color === 'green',
                  {message: 'the color to be kept on the team'});
  });

  await step('a member who is not in an open team sees Join team, and no icon picker', async () => {
    await teamRow(b, 'Design').getByText('Design').click();
    await b.locator('h1', {hasText: 'Design'}).waitFor();
    assert.equal(await b.locator('[data-wc="changeable-team-icon"]').count(), 0);
    await b.locator('[data-wc="join-team"]').click();
    await waitFor(async () => (await b.locator('[data-wc="join-team"]').count()) === 0, {message: 'Join team to go'});
    await waitFor(async () => /2 members/.test(await b.locator('[data-wc="team-members"]').innerText()), {message: 'two members'});
  });

  await step('a private team is in the sidebar of its members only, and its page says so', async () => {
    secret = (await api(a, 'team.create', {'workspace-id': w, name: 'Secret', 'private?': true}))['team-id'];
    await teamRow(a, 'Secret').waitFor();
    await a.waitForTimeout(800);
    assert.equal(await teamRow(b, 'Secret').count(), 0);
    await teamRow(a, 'Secret').getByText('Secret').click();
    await a.locator('h1', {hasText: 'Secret'}).waitFor();
    assert.equal(await a.locator('[data-wc="team-badge"]').innerText(), 'PRIVATE TEAM');
  });

  await step('adding Bob to it shows it to him (the page reads the workspace again)', async () => {
    const members = await api(a, 'workspace.list-members', {'workspace-id': w});
    const bobId = members.find(m => m.email === email('TeamUiBob'))['user-id'];
    await api(a, 'team.add-members', {'team-id': secret, 'user-ids': [bobId]});
    await b.waitForLoadState('load');
    await teamRow(b, 'Secret').waitFor({timeout: 30000});
  });
});
