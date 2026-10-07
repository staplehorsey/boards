// Billing in the app, for the chosen pricing (docs/PRICING.md), against a
// stand-in for Stripe that this test runs:
// - Free: one editor (viewers and commenters free), 1 GB, 5 AI credits; no SSO.
// - Solo $48 a year; Teams $6 per editor a month yearly or $8 monthly; Teams'
//   quantity follows the editors (more charged now, fewer from the renewal).
// - Upgrades now after a summary; downgrades at the period's end (undoable);
//   cancel and resume; a declined card.
// - Extra storage in blocks of 100 GB; AI credits bought ($8 per 100) and
//   kept; who may do it.
//
//   STRIPE_STANDIN_PORT=8742 BOARDS_URL=http://localhost:8732 node tests/server/billing-details.mjs
//
// Needs a server with DEV_AUTH=1, AUTH=builtin, BILLING=on and
//   STRIPE_SECRET_KEY=sk_test_standin STRIPE_WEBHOOK_SECRET=whsec_standin
//   STRIPE_API_BASE=http://127.0.0.1:8742
//   STRIPE_PRICE_SOLO_ANNUAL=price_solo_year STRIPE_PRICE_TEAMS=price_teams_month
//   STRIPE_PRICE_TEAMS_ANNUAL=price_teams_year STRIPE_PRICE_AI_CREDITS=price_ai_credits
//   STRIPE_PRICE_STORAGE=price_storage_month STRIPE_PRICE_STORAGE_ANNUAL=price_storage_year
import {createHmac} from 'node:crypto';
import http from 'node:http';
import {BASE, api, assert, email, login, openSettings, run, step, waitFor} from './lib.mjs';

const PORT = Number(process.env.STRIPE_STANDIN_PORT || 8742);
const SECRET = 'whsec_standin';
const DAY = 86400;
const now = Math.floor(Date.now() / 1000);
const GB = 1024 ** 3;

// ---------------------------------------------------------------------------
// The Stripe stand-in: the few calls the server makes, kept in memory.
const prices = {
  price_solo_year: {unit_amount: 4800, interval: 'year'},
  price_teams_month: {unit_amount: 800, interval: 'month'},
  price_teams_year: {unit_amount: 7200, interval: 'year'},
  price_storage_month: {unit_amount: 130, interval: 'month'},
  price_storage_year: {unit_amount: 1560, interval: 'year'},
  price_ai_credits: {unit_amount: 800, interval: null},
};
const subs = {};
const schedules = {};
const calls = [];
let decline = false;
let sessions = 0;
const run_ = Date.now().toString(36);

const priceObject = id => ({id, object: 'price', unit_amount: prices[id].unit_amount, recurring: prices[id].interval && {interval: prices[id].interval}});
const subObject = s => ({id: s.id, object: 'subscription', customer: s.customer, status: s.status, metadata: s.metadata,
  cancel_at_period_end: s.cancel_at_period_end, schedule: s.schedule,
  items: {data: s.items.map(i => ({id: i.id, quantity: i.quantity, price: priceObject(i.price), current_period_start: s.start, current_period_end: s.end}))}});
const planItem = s => s.items.find(i => !i.price.startsWith('price_storage'));

const standin = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => body += c);
  req.on('end', () => {
    const form = Object.fromEntries(new URLSearchParams(body));
    const path = req.url.split('?')[0].replace(/^\/v1\//, '');
    calls.push({method: req.method, path, form});
    const send = (status, json) => { res.writeHead(status, {'content-type': 'application/json'}); res.end(JSON.stringify(json)); };
    const parts = path.split('/');
    if (req.headers.authorization !== `Basic ${Buffer.from('sk_test_standin:').toString('base64')}`) return send(401, {error: {type: 'invalid_request_error', message: 'bad key'}});
    if (req.method === 'GET' && parts[0] === 'prices') return send(200, priceObject(parts[1]));
    if (parts[0] === 'subscriptions') {
      const s = subs[parts[1]];
      if (!s) return send(404, {error: {type: 'invalid_request_error', message: 'No such subscription'}});
      if (req.method === 'POST') {
        if (form['items[0][price]'] && !form['items[0][id]']) {
          s.items.push({id: `si_storage_${s.id}`, price: form['items[0][price]'], quantity: Number(form['items[0][quantity]'] || 1)});
        } else if (form['items[0][id]']) {
          const item = s.items.find(i => i.id === form['items[0][id]']);
          if (form['items[0][deleted]'] === 'true') s.items = s.items.filter(i => i !== item);
          if (form['items[0][price]']) {
            if (decline) return send(402, {error: {type: 'card_error', message: 'Your card was declined.'}});
            const before = prices[item.price].interval;
            item.price = form['items[0][price]'];
            if (prices[item.price].interval !== before) { s.start = now; s.end = now + (prices[item.price].interval === 'year' ? 365 : 30) * DAY; }
          }
          if (form['items[0][quantity]']) item.quantity = Number(form['items[0][quantity]']);
        }
        if (form.cancel_at_period_end) s.cancel_at_period_end = form.cancel_at_period_end === 'true';
        if (form['metadata[plan]']) s.metadata.plan = form['metadata[plan]'];
      }
      return send(200, subObject(s));
    }
    if (path === 'invoices/create_preview') {
      const s = subs[form.subscription];
      const old = prices[planItem(s).price].unit_amount * planItem(s).quantity;
      const next = prices[form['subscription_details[items][0][price]']].unit_amount * Number(form['subscription_details[items][0][quantity]'] || 1);
      const unused = -Math.round(old / 2), rest = Math.round(next / 2);
      const subtotal = unused + rest, tax = Math.round(subtotal / 10);
      return send(200, {object: 'invoice', currency: 'usd', subtotal, total: subtotal + tax, amount_due: subtotal + tax,
        total_taxes: [{amount: tax}], period_end: s.end,
        lines: {data: [{description: 'Unused time on the old plan', amount: unused}, {description: 'Remaining time on the new plan', amount: rest}]}});
    }
    if (path === 'subscription_schedules' && req.method === 'POST') {
      const id = `sub_sched_${Object.keys(schedules).length + 1}`;
      schedules[id] = {id, status: 'active', subscription: form.from_subscription, phases: []};
      subs[form.from_subscription].schedule = id;
      return send(200, schedules[id]);
    }
    if (parts[0] === 'subscription_schedules') {
      const sc = schedules[parts[1]];
      if (parts[2] === 'release') { sc.status = 'released'; subs[sc.subscription].schedule = null; return send(200, sc); }
      if (req.method === 'POST') {
        sc.phases = [0, 1].map(i => ({start_date: Number(form[`phases[${i}][start_date]`]) || subs[sc.subscription].end,
          items: [{price: form[`phases[${i}][items][0][price]`], quantity: Number(form[`phases[${i}][items][0][quantity]`])}]}));
      }
      return send(200, sc);
    }
    if (path === 'customers') return send(200, {id: `cus_checkout_${Date.now().toString(36)}`});
    if (path === 'checkout/sessions') {
      sessions += 1;
      return send(200, {id: `cs_${run_}_${sessions}`, url: `https://checkout.stripe.com/c/pay/cs_${sessions}`, metadata: Object.fromEntries(
        Object.entries(form).filter(([k]) => k.startsWith('metadata[')).map(([k, v]) => [k.slice(9, -1), v]))});
    }
    send(404, {error: {type: 'invalid_request_error', message: `stand-in: no ${path}`}});
  });
});
await new Promise(r => standin.listen(PORT, '127.0.0.1', r));

async function webhook(event) {
  const payload = JSON.stringify(event);
  const t = Math.floor(Date.now() / 1000);
  const sig = createHmac('sha256', SECRET).update(`${t}.${payload}`).digest('hex');
  const res = await fetch(`${BASE}/stripe/webhook`, {method: 'POST', headers: {'content-type': 'application/json', 'stripe-signature': `t=${t},v1=${sig}`}, body: payload});
  assert.equal(res.status, 200, `the webhook: ${await res.text()}`);
}

// A subscription the way Stripe tells the server about it: a signed webhook.
async function subscribe(w, id, price, plan, quantity = 1) {
  subs[id] = {id, customer: `cus_${id}`, status: 'active', metadata: {workspace_id: w, plan},
    items: [{id: `si_${id}`, price, quantity}], cancel_at_period_end: false, schedule: null, start: now - 10 * DAY, end: now + 20 * DAY};
  await webhook({id: `evt_${id}`, type: 'customer.subscription.created', data: {object: subObject(subs[id])}});
}

const tryApi = (page, action, params) => page.evaluate(async ([action, params]) => {
  const r = await fetch(`/api/${action}`, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify({params})});
  return {status: r.status, body: await r.json().catch(() => null)};
}, [action, params]);
const lastCall = path => calls.filter(c => c.path === path && c.method === 'POST' && Object.keys(c.form).length).at(-1);
async function devCall(who, action, params) {
  const res = await fetch(`${BASE}/api/${action}`, {method: 'POST', headers: {'x-dev-user': who, 'content-type': 'application/json'}, body: JSON.stringify({params})});
  return {status: res.status, body: await res.json().catch(() => null)};
}

try {
  await run('billing details', async browser => {
    const {page} = await login(browser, 'Biller');
    const w = await page.evaluate(() => window.__boards.workspaceId());
    const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
    const openBilling = async () => {
      await page.keyboard.press('Escape');
      await openSettings(page, 'Billing');
      await dialog.locator('[data-wc=compare-plans]').waitFor();
    };
    const invite = async (who, role) => tryApi(page, 'workspace.invite', {'workspace-id': w, email: email(who), role});
    const join = async (who, role) => {
      const r = await invite(who, role);
      assert.equal(r.status, 200, JSON.stringify(r.body));
      assert.equal((await devCall(email(who), 'workspace.accept-invitation', {token: r.body['invite-url'].split('/').pop()})).status, 200);
    };
    let sub;

    await step('Free: one editor, viewers and commenters free; 1 GB, 5 AI credits; no SSO', async () => {
      const info = await api(page, 'workspace.get-billing-info', {'workspace-id': w});
      assert.equal(info.subscription, null);
      assert.deepEqual(info.prices.map(p => [p.plan, p.interval, p['price-cents']]),
        [['solo', 'year', 4800], ['teams', 'month', 800], ['teams', 'year', 7200]]);
      assert.equal(info['ai-credits'].allowance, 5);
      assert.equal(info.storage.limit, GB);
      const second = await invite('BillEd', 'member');
      assert.equal(second.status, 402);
      assert.equal(second.body.error, 'editor-limit');
      assert.match(second.body.message, /Teams plan/);
      await join('BillView', 'viewer');
      await join('BillComm', 'commenter');
      const plan = await api(page, 'workspace.get-plan-info', {'workspace-id': w});
      assert.deepEqual([plan.editors, plan.members, plan['max-editors']], [1, 3, 1]);
      // A viewer can't become an editor on Free either.
      const viewer = (await api(page, 'workspace.list-members', {'workspace-id': w})).find(m => m.email === email('BillView'));
      assert.equal((await tryApi(page, 'workspace.update-member', {'workspace-id': w, 'user-id': viewer['user-id'], role: 'member'})).status, 402);
      const sso = await tryApi(page, 'workspace.update-sign-in-settings', {'workspace-id': w,
        'add-provider': {kind: 'oidc', 'client-id': 'x', 'client-secret': 'y', issuer: 'https://idp.test'}});
      assert.equal(sso.status, 402);
      assert.equal(sso.body.error, 'sso-needs-teams');
    });

    await step('Checkout: Solo by the year; Teams per editor', async () => {
      assert.equal((await tryApi(page, 'workspace.checkout', {'workspace-id': w, plan: 'solo', interval: 'month'})).status, 400, 'Solo is yearly');
      await api(page, 'workspace.checkout', {'workspace-id': w, plan: 'teams', interval: 'year'});
      const c = lastCall('checkout/sessions').form;
      assert.deepEqual([c['line_items[0][price]'], c['line_items[0][quantity]']], ['price_teams_year', '1']);
    });

    await step('the plan comparison: viewers free, Teams per editor by the year or the month', async () => {
      sub = `sub_${Date.now().toString(36)}`;
      await subscribe(w, sub, 'price_solo_year', 'solo');
      await openBilling();
      const compare = dialog.locator('[data-wc=compare-plans]');
      await compare.getByText('Viewers and commenters are free on every plan.').waitFor();
      await dialog.locator('[data-wc=subscription-status]').getByText('Boards Solo (yearly) · $48.00/year').waitFor();
      await compare.locator('[data-plan-option=teams]').getByText('$6.00 per editor a month').waitFor();
      await compare.getByRole('radio', {name: 'Monthly'}).click();
      await compare.locator('[data-plan-option=teams]').getByText('$8.00 per editor a month').waitFor();
      await compare.getByRole('radio', {name: 'Yearly'}).click();
    });

    await step('Solo to Teams yearly: a summary of the charge, then the plan changes at once', async () => {
      await dialog.getByRole('button', {name: 'Switch to Boards Teams (yearly)'}).click();
      const summary = dialog.locator('[data-wc=plan-summary]');
      await summary.getByText('Unused time on the old plan').waitFor();
      // Half of $72 left, less half of $48 unused, plus 10% tax.
      assert.equal(await summary.locator('[data-wc=amount-due]').innerText(), '$13.20');
      await summary.getByRole('button', {name: 'Confirm and pay'}).click();
      await dialog.getByText('Your plan was changed.').waitFor();
      const call = lastCall(`subscriptions/${sub}`);
      assert.deepEqual([call.form['items[0][price]'], call.form['items[0][quantity]'], call.form.proration_behavior],
        ['price_teams_year', '1', 'always_invoice']);
      assert.equal((await api(page, 'workspace.get-plan-info', {'workspace-id': w})).plan, 'teams');
    });

    await step('Teams bills editors: one more is charged now; one fewer from the renewal; viewers never', async () => {
      await join('BillEd2', 'member');
      await waitFor(() => planItem(subs[sub]).quantity === 2, {message: 'two editors billed', timeout: 15000});
      assert.equal(lastCall(`subscriptions/${sub}`).form.proration_behavior, 'always_invoice');
      await join('BillView2', 'viewer');
      const ed = (await api(page, 'workspace.list-members', {'workspace-id': w})).find(m => m.email === email('BillEd2'));
      await api(page, 'workspace.update-member', {'workspace-id': w, 'user-id': ed['user-id'], role: 'viewer'});
      await waitFor(() => planItem(subs[sub]).quantity === 1, {message: 'back to one editor', timeout: 15000});
      assert.equal(lastCall(`subscriptions/${sub}`).form.proration_behavior, 'none');
      await api(page, 'workspace.update-member', {'workspace-id': w, 'user-id': ed['user-id'], role: 'member'});
      await waitFor(() => planItem(subs[sub]).quantity === 2, {message: 'two again', timeout: 15000});
      const info = await api(page, 'workspace.get-billing-info', {'workspace-id': w});
      assert.equal(info.subscription.quantity, 2);
      assert.equal(info['ai-credits'].allowance, 50, '25 per editor, pooled');
      assert.equal(info.storage.limit, 20 * GB, '10 GB per editor, pooled');
    });

    await step('a downgrade waits for the period\'s end with the editors, and can be undone; Solo needs one editor', async () => {
      const preview = await api(page, 'workspace.preview-plan', {'workspace-id': w, plan: 'teams', interval: 'month'});
      assert.deepEqual([preview.when, preview['amount-due-cents'], preview['next-amount-cents']], ['period-end', 0, 1600]);
      await api(page, 'workspace.downgrade-subscription', {'workspace-id': w, plan: 'teams', interval: 'month'});
      const phases = lastCall(`subscription_schedules/${Object.keys(schedules).at(-1)}`).form;
      assert.deepEqual([phases['phases[1][items][0][price]'], phases['phases[1][items][0][quantity]']], ['price_teams_month', '2']);
      assert.equal((await api(page, 'workspace.get-billing-info', {'workspace-id': w}))['pending-change'].interval, 'month');
      await api(page, 'workspace.cancel-downgrade', {'workspace-id': w});
      const solo = await tryApi(page, 'workspace.downgrade-subscription', {'workspace-id': w, plan: 'solo'});
      assert.equal(solo.status, 409);
      assert.match(solo.body.message, /free/);
    });

    await step('extra storage: blocks of 100 GB billed with the plan, more now, fewer later', async () => {
      const r = await api(page, 'workspace.set-storage-blocks', {'workspace-id': w, blocks: 2});
      assert.equal(r.limit, 20 * GB + 200 * GB);
      const item = subs[sub].items.find(i => i.price === 'price_storage_year');
      assert.equal(item.quantity, 2, 'yearly blocks for a yearly plan');
      await api(page, 'workspace.set-storage-blocks', {'workspace-id': w, blocks: 0});
      assert.ok(!subs[sub].items.some(i => i.price.startsWith('price_storage')));
      assert.equal(lastCall(`subscriptions/${sub}`).form.proration_behavior, 'none');
      await openBilling();
      await dialog.locator('[data-wc=storage-addon]').getByText(/\$1\.30 a month per 100 GB/).waitFor();
    });

    await step('AI credits: buy 100 for $8; they are added once and kept', async () => {
      const {url} = await api(page, 'workspace.buy-ai-credits', {'workspace-id': w, packs: 1});
      assert.match(url, /checkout\.stripe\.com/);
      const c = lastCall('checkout/sessions').form;
      assert.deepEqual([c.mode, c['line_items[0][price]'], c['line_items[0][quantity]'], c['metadata[credits]']], ['payment', 'price_ai_credits', '1', '100']);
      const session = {id: `cs_${run_}_${sessions}`, object: 'checkout.session', payment_status: 'paid',
        metadata: {kind: 'ai-credits', workspace_id: w, credits: '100'}};
      await webhook({id: `evt_cs_${run_}_${sessions}`, type: 'checkout.session.completed', data: {object: session}});
      await webhook({id: `evt_cs_${run_}_${sessions}_again`, type: 'checkout.session.completed', data: {object: session}});
      const credits = await api(page, 'workspace.get-ai-credits', {'workspace-id': w});
      assert.deepEqual([credits.allowance, credits['bought-left'], credits.left], [50, 100, 150]);
      await page.reload();
      await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
      await openBilling();
      await dialog.locator('[data-wc=ai-credits]').getByText(/150 left/).waitFor();
      await dialog.locator('[data-wc=ai-credits]').getByRole('button', {name: 'Buy 100 credits for $8.00'}).waitFor();
      // Members who aren't admins see the credits but can't buy.
      assert.equal((await devCall(email('BillComm'), 'workspace.get-ai-credits', {'workspace-id': w})).status, 200);
      assert.equal((await devCall(email('BillComm'), 'workspace.buy-ai-credits', {'workspace-id': w})).status, 403);
      assert.equal((await devCall(email('BillEd2'), 'workspace.get-billing-info', {'workspace-id': w})).status, 403);
    });

    await step('a declined card changes nothing; cancelling at the period\'s end, then resuming', async () => {
      decline = true;
      planItem(subs[sub]).price = 'price_teams_month';
      const d = await tryApi(page, 'workspace.confirm-switch-plan', {'workspace-id': w, plan: 'teams', interval: 'year'});
      assert.equal(d.status, 402);
      assert.equal(d.body.message, 'Your card was declined.');
      assert.equal(planItem(subs[sub]).price, 'price_teams_month');
      decline = false;
      await openBilling();
      await dialog.getByRole('button', {name: 'Cancel subscription…'}).click();
      await dialog.locator('[data-wc=cancel-summary]').getByRole('button', {name: 'Cancel subscription'}).click();
      await dialog.getByText('The subscription ends at the end of the period.').waitFor();
      assert.equal(subs[sub].cancel_at_period_end, true);
      await dialog.getByRole('button', {name: 'Resume subscription'}).click();
      await dialog.getByText('The subscription continues.').waitFor();
      assert.equal(subs[sub].cancel_at_period_end, false);
    });
  });
} finally {
  standin.close();
}
