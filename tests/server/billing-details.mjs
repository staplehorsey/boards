// Billing details in the app, against a stand-in for Stripe that this test
// runs: compare the plans by the month or the year, upgrade now after a
// summary of the charge (Stripe's invoice preview), downgrade at the end of
// the period (and undo it), cancel at the end of the period (and resume), a
// declined card, and who may do it.
//
//   STRIPE_STANDIN_PORT=8742 BOARDS_URL=http://localhost:8732 node tests/server/billing-details.mjs
//
// Needs a server with DEV_AUTH=1, BILLING=on and
//   STRIPE_SECRET_KEY=sk_test_standin STRIPE_WEBHOOK_SECRET=whsec_standin
//   STRIPE_API_BASE=http://127.0.0.1:8742
//   STRIPE_PRICE_SOLO=price_solo_month STRIPE_PRICE_TEAMS=price_teams_month
//   STRIPE_PRICE_SOLO_ANNUAL=price_solo_year STRIPE_PRICE_TEAMS_ANNUAL=price_teams_year
import {createHmac} from 'node:crypto';
import http from 'node:http';
import {BASE, api, assert, email, login, openSettings, run, step, waitFor} from './lib.mjs';

const PORT = Number(process.env.STRIPE_STANDIN_PORT || 8742);
const SECRET = 'whsec_standin';
const DAY = 86400;
const now = Math.floor(Date.now() / 1000);

// ---------------------------------------------------------------------------
// The Stripe stand-in: the few calls the server makes, kept in memory.
const prices = {
  price_solo_month: {unit_amount: 299, interval: 'month'},
  price_teams_month: {unit_amount: 29900, interval: 'month'},
  price_solo_year: {unit_amount: 2990, interval: 'year'},
  price_teams_year: {unit_amount: 299000, interval: 'year'},
};
const subs = {};
const schedules = {};
const calls = [];
let decline = false;

const priceObject = id => ({id, object: 'price', unit_amount: prices[id].unit_amount, recurring: {interval: prices[id].interval}});
const subObject = s => ({id: s.id, object: 'subscription', customer: s.customer, status: s.status, metadata: s.metadata,
  cancel_at_period_end: s.cancel_at_period_end, schedule: s.schedule,
  items: {data: [{id: `si_${s.id}`, quantity: 1, price: priceObject(s.price), current_period_start: s.start, current_period_end: s.end}]}});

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
        if (form['items[0][price]']) {
          if (decline) return send(402, {error: {type: 'card_error', message: 'Your card was declined.'}});
          const before = prices[s.price].interval;
          s.price = form['items[0][price]'];
          if (prices[s.price].interval !== before) { s.start = now; s.end = now + (prices[s.price].interval === 'year' ? 365 : 30) * DAY; }
        }
        if (form.cancel_at_period_end) s.cancel_at_period_end = form.cancel_at_period_end === 'true';
        if (form['metadata[plan]']) s.metadata.plan = form['metadata[plan]'];
      }
      return send(200, subObject(s));
    }
    if (path === 'invoices/create_preview') {
      const s = subs[form.subscription];
      const old = prices[s.price].unit_amount, next = prices[form['subscription_details[items][0][price]']].unit_amount;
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
          items: [{price: form[`phases[${i}][items][0][price]`]}]}));
      }
      return send(200, sc);
    }
    if (path === 'customers') return send(200, {id: `cus_checkout_${Date.now().toString(36)}`});
    if (path === 'checkout/sessions') return send(200, {id: 'cs_1', url: `https://checkout.stripe.com/c/pay/cs_1`});
    send(404, {error: {type: 'invalid_request_error', message: `stand-in: no ${path}`}});
  });
});
await new Promise(r => standin.listen(PORT, '127.0.0.1', r));

// A subscription the way Stripe tells the server about it: a signed webhook.
async function subscribe(w, id, price, plan) {
  subs[id] = {id, customer: `cus_${id}`, status: 'active', metadata: {workspace_id: w, plan}, price,
    cancel_at_period_end: false, schedule: null, start: now - 10 * DAY, end: now + 20 * DAY};
  const payload = JSON.stringify({id: `evt_${id}`, type: 'customer.subscription.created', data: {object: subObject(subs[id])}});
  const t = Math.floor(Date.now() / 1000);
  const sig = createHmac('sha256', SECRET).update(`${t}.${payload}`).digest('hex');
  const res = await fetch(`${BASE}/stripe/webhook`, {method: 'POST', headers: {'content-type': 'application/json', 'stripe-signature': `t=${t},v1=${sig}`}, body: payload});
  assert.equal(res.status, 200, `the webhook (STRIPE_WEBHOOK_SECRET=whsec_standin): ${await res.text()} ${payload}`);
}

const tryApi = (page, action, params) => page.evaluate(async ([action, params]) => {
  const r = await fetch(`/api/${action}`, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify({params})});
  return {status: r.status, body: await r.json().catch(() => null)};
}, [action, params]);
const lastCall = path => calls.filter(c => c.path === path && c.method === 'POST' && Object.keys(c.form).length).at(-1);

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

    await step('without a subscription: the prices by the month and the year; Checkout takes the yearly price', async () => {
      const info = await api(page, 'workspace.get-billing-info', {'workspace-id': w});
      assert.equal(info.subscription, null);
      assert.equal(info['annual?'], true);
      assert.deepEqual(info.prices.map(p => [p.plan, p.interval, p['price-cents']]),
        [['solo', 'month', 299], ['solo', 'year', 2990], ['teams', 'month', 29900], ['teams', 'year', 299000]]);
      const {url} = await api(page, 'workspace.checkout', {'workspace-id': w, plan: 'teams', interval: 'year'});
      assert.match(url, /checkout\.stripe\.com/);
      assert.equal(lastCall('checkout/sessions').form['line_items[0][price]'], 'price_teams_year');
    });

    await step('compare plans: the yearly prices say what they save', async () => {
      await subscribe(w, `sub_${Date.now().toString(36)}`, 'price_solo_month', 'solo');
      await openBilling();
      await dialog.locator('[data-wc=subscription-status]').getByText('Boards Solo (monthly) · $2.99/month').waitFor();
      await dialog.getByRole('radio', {name: 'Yearly'}).click();
      await dialog.locator('[data-plan-option=teams]').getByText('$2,990.00/year · unlimited members · saves $598.00 a year').waitFor();
    });

    await step('an upgrade shows what is charged now, then changes the plan at once', async () => {
      await dialog.getByRole('button', {name: 'Switch to Boards Teams (yearly)'}).click();
      const summary = dialog.locator('[data-wc=plan-summary]');
      await summary.getByText('Unused time on the old plan').waitFor();
      // Half of $2,990 left, less half of $2.99 unused, plus 10% tax.
      assert.equal(await summary.locator('[data-wc=amount-due]').innerText(), '$1,642.85');
      await summary.getByText('Tax').waitFor();
      await summary.getByRole('button', {name: 'Confirm and pay'}).click();
      await dialog.getByText('Your plan was changed.').waitFor();
      const call = lastCall(`subscriptions/${Object.keys(subs).at(-1)}`);
      assert.equal(call.form['items[0][price]'], 'price_teams_year');
      assert.equal(call.form.proration_behavior, 'always_invoice');
      assert.equal(call.form.payment_behavior, 'error_if_incomplete');
      assert.equal((await api(page, 'workspace.get-plan-info', {'workspace-id': w})).plan, 'teams');
      await dialog.locator('[data-wc=subscription-status]').getByText('Boards Teams (yearly)', {exact: false}).waitFor();
    });

    await step('a downgrade waits for the end of the period, without a charge, and can be undone', async () => {
      const preview = await api(page, 'workspace.preview-plan', {'workspace-id': w, plan: 'teams', interval: 'month'});
      assert.equal(preview.when, 'period-end');
      assert.equal(preview['amount-due-cents'], 0);
      await dialog.getByRole('radio', {name: 'Monthly'}).click();
      await dialog.getByRole('button', {name: 'Switch to Boards Teams (monthly)'}).click();
      const summary = dialog.locator('[data-wc=plan-summary]');
      await summary.getByText('Nothing is charged now.').waitFor();
      await summary.getByRole('button', {name: 'Confirm downgrade'}).click();
      await dialog.getByText('Your plan changes at the end of the period.').waitFor();
      const info = await api(page, 'workspace.get-billing-info', {'workspace-id': w});
      assert.deepEqual([info['pending-change'].plan, info['pending-change'].interval], ['teams', 'month']);
      assert.equal(info.subscription.plan, 'teams');
      assert.equal(info.subscription.interval, 'year', 'still yearly until then');
      const phases = lastCall(`subscription_schedules/${Object.keys(schedules).at(-1)}`).form;
      assert.equal(phases['phases[1][items][0][price]'], 'price_teams_month');
      assert.equal(phases.end_behavior, 'release');
      await dialog.locator('[data-wc=subscription-status]').getByText(/Changes to Boards Teams \(monthly\) on/).waitFor();
      await dialog.getByRole('button', {name: 'Cancel downgrade'}).click();
      await dialog.getByText('The plan change was cancelled.').waitFor();
      assert.equal((await api(page, 'workspace.get-billing-info', {'workspace-id': w}))['pending-change'], null);
    });

    await step('Solo is for one member: with two, it can\'t be chosen', async () => {
      const inv = await api(page, 'workspace.invite', {'workspace-id': w, email: email('Billmate')});
      const res = await fetch(`${BASE}/api/workspace.accept-invitation`, {method: 'POST',
        headers: {'x-dev-user': email('Billmate'), 'content-type': 'application/json'},
        body: JSON.stringify({params: {token: inv['invite-url'].split('/').pop()}})});
      assert.equal(res.status, 200);
      const preview = await api(page, 'workspace.preview-plan', {'workspace-id': w, plan: 'solo', interval: 'year'});
      assert.match(preview.blocked, /one member/);
      const r = await tryApi(page, 'workspace.downgrade-subscription', {'workspace-id': w, plan: 'solo', interval: 'year'});
      assert.equal(r.status, 409);
      // A member who isn't an admin sees none of it.
      const other = await fetch(`${BASE}/api/workspace.get-billing-info`, {method: 'POST',
        headers: {'x-dev-user': email('Billmate'), 'content-type': 'application/json'}, body: JSON.stringify({params: {'workspace-id': w}})});
      assert.equal(other.status, 403);
    });

    await step('a declined card changes nothing', async () => {
      decline = true;
      const r = await tryApi(page, 'workspace.confirm-switch-plan', {'workspace-id': w, plan: 'teams', interval: 'year'});
      assert.equal(r.status, 400, 'already on it');
      const sub = Object.keys(subs).at(-1);
      subs[sub].price = 'price_teams_month';
      const d = await tryApi(page, 'workspace.confirm-switch-plan', {'workspace-id': w, plan: 'teams', interval: 'year'});
      assert.equal(d.status, 402);
      assert.equal(d.body.message, 'Your card was declined.');
      assert.equal(subs[sub].price, 'price_teams_month');
      decline = false;
    });

    await step('cancelling: a summary first; it ends with the period and can be resumed', async () => {
      await openBilling();
      await dialog.getByRole('button', {name: 'Cancel subscription…'}).click();
      const summary = dialog.locator('[data-wc=cancel-summary]');
      await summary.getByText(/after that it is read-only/).waitFor();
      await summary.getByRole('button', {name: 'Cancel subscription'}).click();
      await dialog.getByText('The subscription ends at the end of the period.').waitFor();
      const sub = Object.keys(subs).at(-1);
      assert.equal(subs[sub].cancel_at_period_end, true);
      await dialog.locator('[data-wc=subscription-status]').getByText(/Ends on/).waitFor();
      await dialog.getByRole('button', {name: 'Resume subscription'}).click();
      await dialog.getByText('The subscription continues.').waitFor();
      assert.equal(subs[sub].cancel_at_period_end, false);
      await waitFor(async () => (await api(page, 'workspace.get-plan-info', {'workspace-id': w})).plan === 'teams', {message: 'still Teams'});
    });
  });
} finally {
  standin.close();
}
