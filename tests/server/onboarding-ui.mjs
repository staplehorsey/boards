// Onboarding: the tour for someone invited to a board (original
// onboarding.tour.invite-to-file: welcome, the toolbar, comments; once per
// account), and the team home intro ("Give your team a home": a doc or a
// board as the team's home, or "Hide the home tab").
//
// Tours never start under automation (navigator.webdriver), as in the
// original; this test sets localStorage boards.tours=force.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/onboarding-ui.mjs
import {BASE, api, assert, email, login, ready, run, step, waitFor} from './lib.mjs';

async function loginWithTours(browser, name, path = '/') {
  const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
  await ctx.addInitScript(() => localStorage.setItem('boards.tours', 'force'));
  const page = await ctx.newPage();
  page.on('pageerror', e => console.log(`[${name}] pageerror:`, e.message));
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(email(name))}&name=${encodeURIComponent(name)}&next=${encodeURIComponent(path)}`);
  await ready(page);
  return {ctx, page};
}

await run('onboarding', async browser => {
  const alice = await login(browser, 'OnbAlice');
  const a = alice.page;
  // The app's own first-run tour (local.tour) is not what this test is about.
  await a.evaluate(() => localStorage.setItem('boards.tour.seen', '1'));
  const workspaceId = await a.evaluate(() => window.__boards.workspaceId());
  const boardId = await a.evaluate(() => window.__boards.selectedId());
  const tour = p => p.locator('[data-wc="invite-to-file-tour"]');

  await step('someone invited to a board gets the three-step tour, once', async () => {
    await api(a, 'items.share', {'item-id': boardId, email: email('OnbBob Lee'), role: 'editor'});
    const bob = await loginWithTours(browser, 'OnbBob Lee', `/?item=${boardId}`);
    const b = bob.page;
    await tour(b).waitFor({timeout: 15000});
    let text = await tour(b).innerText();
    assert.match(text, /Welcome, OnbBob!/);
    assert.match(text, /Your teammate OnbAlice wants you to collaborate on this board\. Take a quick tour to get started\./);
    assert.match(text, /1 of 3/);
    await b.locator('[data-wc="tour-next"]').click();
    await tour(b).getByText('2 of 3').waitFor();
    text = await tour(b).innerText();
    assert.match(text, /The toolbar is where you’ll find objects and templates/);
    assert.match(text, /2 of 3/);
    await b.locator('[data-wc="tour-next"]').click();
    await tour(b).getByText('3 of 3').waitFor();
    text = await tour(b).innerText();
    assert.match(text, /Share feedback with your team/);
    assert.match(text, /Select an object to leave a comment, and use the @ symbol/);
    await b.locator('[data-wc="tour-done"]').click();
    await tour(b).waitFor({state: 'detached'});
    // Shown once: not again after a reload.
    await b.reload();
    await ready(b);
    await b.waitForTimeout(2500);
    assert.equal(await tour(b).count(), 0);
    await bob.ctx.close();
  });

  await step('someone who wasn\'t invited to a file gets no tour', async () => {
    const carol = await loginWithTours(browser, 'OnbCarol');
    await carol.page.waitForTimeout(2500);
    assert.equal(await tour(carol.page).count(), 0);
    await carol.ctx.close();
  });

  // A team's page, from its row in the sidebar.
  const openTeam = async name => {
    const row = a.locator('[data-wc="team-section"]').filter({hasText: name});
    await row.waitFor();
    await row.getByText(name, {exact: true}).click();
    await a.locator('h1', {hasText: name}).waitFor();
  };

  await step('a team without a home offers one to its admin; a doc home is made and opened', async () => {
    const {'team-id': team, 'section-id': section} = await api(a, 'team.create', {'workspace-id': workspaceId, name: 'Design'});
    await openTeam('Design');
    const intro = a.locator('[data-wc="team-home-intro"]');
    await intro.waitFor();
    assert.match(await intro.innerText(), /Give your team a home[\s\S]*This is a great place to highlight important team information\.[\s\S]*Start with a doc template[\s\S]*Start with a board template[\s\S]*Hide the home tab/);
    await a.locator('[data-wc="team-home-doc"]').click();
    await waitFor(async () => (await api(a, 'team.get-team', {'team-id': team}))['home-item-id'], {message: 'the team home set'});
    const home = (await api(a, 'team.get-team', {'team-id': team}))['home-item-id'];
    const item = await api(a, 'items.get', {'item-id': home});
    assert.equal(item.title, 'Design Home');
    assert.equal(item['parent-id'], section);
    await a.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await openTeam('Design');
    await a.locator('[data-wc="team-home"]').waitFor();
    assert.equal(await intro.count(), 0);
  });

  await step('"Hide the home tab" puts the offer away, and says where to find it', async () => {
    const {'team-id': team, 'section-id': section} = await api(a, 'team.create', {'workspace-id': workspaceId, name: 'Ops'});
    await openTeam('Ops');
    await a.locator('[data-wc="team-home-intro"]').waitFor();
    await a.locator('[data-wc="team-home-hide"]').click();
    await a.getByText('If you want to add a Team Home later, you can right-click any file.').waitFor();
    await a.locator('[data-wc="team-home-intro"]').waitFor({state: 'detached'});
    assert.equal((await api(a, 'team.get-team', {'team-id': team}))['hide-home-tab-intro?'], true);
  });
});
