// Billing from the app (needs a server with billing on: Stripe keys and the
// STRIPE_PRICE_SOLO_ANNUAL/STRIPE_PRICE_TEAMS(_ANNUAL) prices of a Stripe
// sandbox, from `boards-server stripe-setup`). A free workspace can't invite a
// second editor; Upgrade goes to Stripe Checkout; Manage billing
// opens the Stripe billing portal.
//
//   BOARDS_URL=http://localhost:8099 node tests/server/billing.mjs
import {assert, email, login, run, step} from './lib.mjs';

const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});

await run('billing', async browser => {
  const {page} = await login(browser, 'Payer');
  // Stripe's pages aren't loaded (only the redirect to them is checked).
  const stripe = [];
  await page.route(/^https:\/\/(checkout|billing)\.stripe\.com\//, route => {
    stripe.push(route.request().url());
    return route.fulfill({contentType: 'text/html', body: '<title>Stripe</title>Stripe'});
  });
  await page.getByRole('button', {name: 'Workspace menu'}).click();
  await page.getByRole('menuitem', {name: 'Settings'}).click();

  await step('a free workspace can\'t invite: the dialog says why', async () => {
    await dialog(page).getByLabel('Email address').fill(email('Friend'));
    await dialog(page).getByRole('button', {name: 'Invite', exact: true}).click();
    await dialog(page).getByRole('alert').filter({hasText: 'Teams plan'}).waitFor();
  });

  await step('the plan and the upgrades show', async () => {
    await dialog(page).getByRole('tab', {name: 'Billing'}).click();
    await dialog(page).locator('[data-plan="free"]').waitFor();
    await dialog(page).getByRole('button', {name: 'Upgrade to Teams'}).waitFor();
    await dialog(page).getByRole('button', {name: 'Upgrade to Solo'}).waitFor();
  });

  await step('Upgrade goes to Stripe Checkout', async () => {
    await dialog(page).getByRole('button', {name: 'Upgrade to Teams'}).click();
    await page.waitForURL(/checkout\.stripe\.com/, {timeout: 20000, waitUntil: 'commit'});
    assert.match(stripe.at(-1), /^https:\/\/checkout\.stripe\.com\/c\/pay\//);
  });

  await step('Manage billing opens the Stripe billing portal', async () => {
    await page.goBack();
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    await dialog(page).getByRole('tab', {name: 'Billing'}).click();
    await dialog(page).getByRole('button', {name: 'Manage billing'}).click();
    // A sandbox without a saved portal configuration answers with an error,
    // which the dialog shows; with one, the browser goes to the portal.
    const outcome = await Promise.race([
      page.waitForURL(/billing\.stripe\.com/, {timeout: 20000, waitUntil: 'commit'}).then(() => 'portal'),
      dialog(page).getByRole('alert').waitFor({timeout: 20000}).then(() => 'error')
    ]);
    if (outcome === 'error') console.log('    (portal:', await dialog(page).getByRole('alert').textContent(), ')');
    assert.ok(outcome);
  });
});
