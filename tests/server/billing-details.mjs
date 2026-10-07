// Billing in the app, for the chosen pricing (docs/PRICING.md), against a
// stand-in for Stripe that this test runs:
// - a 14-day trial (3 editors, 5 GB, 25 AI credits), read-only once it ends;
// - Solo $48 a year; Team $600 a year with 10 editor seats and 10-seat packs
//   at $500 (more now, prorated; fewer at the renewal); viewers free;
// - Solo to Team now after a summary; Team to Solo at the renewal (undoable);
// - storage blocks, AI credits ($8 per 100), cancel and resume, a declined
//   card, and who may do it.
//
//   STRIPE_STANDIN_PORT=8742 BOARDS_URL=http://localhost:8732 node tests/server/billing-details.mjs
//
// Needs a server with DEV_AUTH=1, AUTH=builtin, BILLING=on,
// PLATFORM_ADMINS including OWNER_EMAIL (default owner@example.com), and
//   STRIPE_SECRET_KEY=sk_test_standin STRIPE_WEBHOOK_SECRET=whsec_standin
//   STRIPE_API_BASE=http://127.0.0.1:8742
//   STRIPE_PRICE_SOLO_ANNUAL=price_solo_year STRIPE_PRICE_TEAM=price_team_year
//   STRIPE_PRICE_TEAM_PACK=price_pack_year STRIPE_PRICE_AI_CREDITS=price_ai_credits
//   STRIPE_PRICE_STORAGE=price_storage_year
import {createHmac} from 'node:crypto';
import http from 'node:http';
import {BASE, api, assert, email, login, openSettings, run, step} from './lib.mjs';

const PORT = Number(process.env.STRIPE_STANDIN_PORT || 8742);
const ADMIN = process.env.OWNER_EMAIL || 'owner@example.com';
const SECRET = 'whsec_standin';
const DAY = 86400;
const now = Math.floor(Date.now() / 1000);
const GB = 1024 ** 3;

// ---------------------------------------------------------------------------
// The Stripe stand-in: the few calls the server makes, kept in memory.
const prices = {
  price_solo_year: 4800, price_team_year: 60000, price_pack_year: 50000, price_storage_year: 1560, price_ai_credits: 800,
};
const recurring = id => id !== 'price_ai_credits';
const subs = {};
const schedules = {};
const calls = [];
let decline = false;
let sessions = 0;
const runId = Date.now().toString(36);

const priceObject = id => ({id, object: 'price', unit_amount: prices[id], recurring: recurring(id) ? {interval: 'year'} : null});
const subObject = s => ({id: s.id, object: 'subscription', customer: s.customer, status: s.status, metadata: s.metadata,
  cancel_at_period_end: s.cancel_at_period_end, schedule: s.schedule,
  items: {data: s.items.map(i => ({id: i.id, quantity: i.quantity, price: priceObject(i.price), current_period_start: s.start, current_period_end: s.end}))}});
const item = (s, price) => s.items.find(i => i.price === price);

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
        const adds = form.proration_behavior === 'always_invoice';
        if (decline && adds) return send(402, {error: {type: 'card_error', message: 'Your card was declined.'}});
        for (let n = 0; form[`items[${n}][id]`] || form[`items[${n}][price]`]; n++) {
          const k = f => form[`items[${n}][${f}]`];
          let it = k('id') && s.items.find(i => i.id === k('id'));
          if (k('deleted') === 'true') { s.items = s.items.filter(i => i !== it); continue; }
          if (!it) { it = {id: `si_${s.id}_${s.items.length}_${Date.now()}`, price: k('price'), quantity: 1}; s.items.push(it); }
          if (k('price')) it.price = k('price');
          if (k('quantity')) it.quantity = Number(k('quantity'));
        }
        if (form.cancel_at_period_end) s.cancel_at_period_end = form.cancel_at_period_end === 'true';
        if (form['metadata[plan]']) s.metadata.plan = form['metadata[plan]'];
      }
      return send(200, subObject(s));
    }
    if (path === 'invoices/create_preview') {
      const s = subs[form.subscription];
      const old = s.items.reduce((n, i) => n + prices[i.price] * i.quantity, 0);
      let next = 0;
      for (let n = 0; form[`subscription_details[items][${n}][price]`]; n++) {
        next += prices[form[`subscription_details[items][${n}][price]`]] * Number(form[`subscription_details[items][${n}][quantity]`] || 1);
      }
      const unused = -Math.round(old / 2), rest = Math.round(next / 2);
      const subtotal = unused + rest, tax = Math.round(subtotal / 10);
      return send(200, {object: 'invoice', currency: 'usd', subtotal, total: subtotal + tax, amount_due: subtotal + tax,
        total_taxes: [{amount: tax}], period_end: s.end,
        lines: {data: [{description: 'Unused time on the old plan', amount: unused}, {description: 'Remaining time on the new plan', amount: rest}]}});
    }
    if (path === 'subscription_schedules' && req.method === 'POST') {
      const id = `sub_sched_${runId}_${Object.keys(schedules).length + 1}`;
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
    if (path === 'customers') return send(200, {id: `cus_checkout_${runId}_${Date.now().toString(36)}`});
    if (path === 'checkout/sessions') {
      sessions += 1;
      return send(200, {id: `cs_${runId}_${sessions}`, url: `https://checkout.stripe.com/c/pay/cs_${sessions}`});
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
async function subscribe(w, id, plan, items) {
  subs[id] = {id, customer: `cus_${id}`, status: 'active', metadata: {workspace_id: w, plan},
    items: items.map(([price, quantity], n) => ({id: `si_${id}_${n}`, price, quantity})),
    cancel_at_period_end: false, schedule: null, start: now - 10 * DAY, end: now + 355 * DAY};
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
      await page.reload();
      await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
      await openSettings(page, 'Billing');
      await dialog.getByText('Plan and billing').waitFor();
    };
    const invite = async (inWs, who, role) => tryApi(page, 'workspace.invite', {'workspace-id': inWs, email: email(who), role});
    const join = async (inWs, who, role) => {
      const r = await invite(inWs, who, role);
      assert.equal(r.status, 200, JSON.stringify(r.body));
      assert.equal((await devCall(email(who), 'workspace.accept-invitation', {token: r.body['invite-url'].split('/').pop()})).status, 200);
    };
    const info = () => api(page, 'workspace.get-billing-info', {'workspace-id': w});
    let sub;

    await step('a new workspace is on a 14-day trial: 3 editors, 5 GB, 25 AI credits; viewers free', async () => {
      const i = await info();
      assert.equal(i.plan, 'trial');
      const days = (new Date(i['trial-ends']) - Date.now()) / 86400e3;
      assert.ok(days > 13.9 && days <= 14, `trial ends in ${days} days`);
      assert.deepEqual([i.seats.used, i.seats.purchased, i.storage.limit, i['ai-credits'].allowance], [1, 3, 5 * GB, 25]);
      assert.deepEqual(i.prices.map(p => [p.plan, p['price-cents'], p.seats]), [['solo', 4800, 1], ['teams', 60000, 10]]);
      await join(w, 'BillEd1', 'member');
      await join(w, 'BillEd2', 'member');
      const fourth = await invite(w, 'BillEd3', 'member');
      assert.equal(fourth.status, 402);
      assert.equal(fourth.body.error, 'seat-limit');
      assert.match(fourth.body.message, /3 editor seats/);
      await join(w, 'BillView', 'viewer');
      await join(w, 'BillComm', 'commenter');
      await openBilling();
      await dialog.locator('[data-wc=trial-status]').getByText(/Trial: 14 days left\./).waitFor();
      await dialog.locator('[data-wc=compare-plans]').getByText('Viewers and commenters are free on every plan.').waitFor();
    });

    await step('Checkout: Solo needs one editor; Team starts with its 10 seats', async () => {
      const solo = await tryApi(page, 'workspace.checkout', {'workspace-id': w, plan: 'solo'});
      assert.equal(solo.status, 409);
      await api(page, 'workspace.checkout', {'workspace-id': w, plan: 'teams'});
      const c = lastCall('checkout/sessions').form;
      assert.deepEqual([c['line_items[0][price]'], c['line_items[0][quantity]'], c['line_items[1][price]']], ['price_team_year', '1', undefined]);
      await api(page, 'workspace.checkout', {'workspace-id': w, plan: 'teams', packs: 2});
      const c2 = lastCall('checkout/sessions').form;
      assert.deepEqual([c2['line_items[1][price]'], c2['line_items[1][quantity]']], ['price_pack_year', '2']);
    });

    await step('Team: 10 seats; a pack adds 10 now, prorated; fewer packs wait for the renewal', async () => {
      sub = `sub_${runId}_team`;
      await subscribe(w, sub, 'teams', [['price_team_year', 1]]);
      let i = await info();
      assert.deepEqual([i.plan, i.seats.used, i.seats.purchased, i.storage.limit, i['ai-credits'].allowance], ['teams', 3, 10, 100 * GB, 250]);
      await openBilling();
      const seats = dialog.locator('[data-wc=seats]');
      await seats.getByText('3 of 10 seats used.', {exact: false}).waitFor();
      await seats.getByRole('button', {name: 'Buy 10 more seats ($500.00 a year)'}).click();
      await dialog.getByText('10 more seats are yours.').waitFor();
      assert.deepEqual([item(subs[sub], 'price_pack_year').quantity, lastCall(`subscriptions/${sub}`).form.proration_behavior], [1, 'always_invoice']);
      i = await info();
      assert.deepEqual([i.seats.purchased, i['ai-credits'].allowance, i.storage.limit], [20, 500, 200 * GB]);
      await api(page, 'workspace.set-seat-packs', {'workspace-id': w, packs: 0});
      assert.equal(lastCall(`subscriptions/${sub}`).form.proration_behavior, 'none');
      assert.ok(!item(subs[sub], 'price_pack_year'), 'billed without the pack from the renewal');
      i = await info();
      assert.equal(i.seats.purchased, 20, 'the seats stay until the renewal');
      assert.equal(i.seats['packs-next'].packs, 0);
      // Over 250 seats: contact us.
      assert.equal((await tryApi(page, 'workspace.set-seat-packs', {'workspace-id': w, packs: 25})).status, 400);
      // Team to Solo needs one editor.
      assert.equal((await tryApi(page, 'workspace.downgrade-subscription', {'workspace-id': w, plan: 'solo'})).status, 409);
    });

    await step('extra storage: blocks of 100 GB billed yearly with the plan', async () => {
      const r = await api(page, 'workspace.set-storage-blocks', {'workspace-id': w, blocks: 2});
      assert.equal(r.limit, 200 * GB + 200 * GB);
      assert.equal(item(subs[sub], 'price_storage_year').quantity, 2);
      await api(page, 'workspace.set-storage-blocks', {'workspace-id': w, blocks: 0});
      assert.ok(!item(subs[sub], 'price_storage_year'));
    });

    await step('AI credits: buy 100 for $8; they are added once and kept', async () => {
      const {url} = await api(page, 'workspace.buy-ai-credits', {'workspace-id': w, packs: 1});
      assert.match(url, /checkout\.stripe\.com/);
      const c = lastCall('checkout/sessions').form;
      assert.deepEqual([c.mode, c['line_items[0][price]'], c['metadata[credits]']], ['payment', 'price_ai_credits', '100']);
      const session = {id: `cs_${runId}_${sessions}`, object: 'checkout.session', payment_status: 'paid',
        metadata: {kind: 'ai-credits', workspace_id: w, credits: '100'}};
      await webhook({id: `evt_cs_${runId}_${sessions}`, type: 'checkout.session.completed', data: {object: session}});
      await webhook({id: `evt_cs_${runId}_${sessions}_again`, type: 'checkout.session.completed', data: {object: session}});
      const credits = await api(page, 'workspace.get-ai-credits', {'workspace-id': w});
      assert.deepEqual([credits.allowance, credits['bought-left'], credits.left], [500, 100, 600]);
      assert.equal((await devCall(email('BillComm'), 'workspace.buy-ai-credits', {'workspace-id': w})).status, 403);
      assert.equal((await devCall(email('BillEd2'), 'workspace.get-billing-info', {'workspace-id': w})).status, 403);
    });

    await step('a declined card adds no seats; cancelling at the period\'s end, then resuming', async () => {
      decline = true;
      const d = await tryApi(page, 'workspace.set-seat-packs', {'workspace-id': w, packs: 3});
      assert.equal(d.status, 402);
      assert.equal(d.body.message, 'Your card was declined.');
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

    await step('Solo to Team now after a summary; Team to Solo waits for the renewal and can be undone', async () => {
      const w2 = (await api(page, 'workspace.create', {name: `Solo ${runId}`}))['workspace-id'];
      await api(page, 'workspace.checkout', {'workspace-id': w2, plan: 'solo'});
      assert.equal(lastCall('checkout/sessions').form['line_items[0][price]'], 'price_solo_year');
      const solo = `sub_${runId}_solo`;
      await subscribe(w2, solo, 'solo', [['price_solo_year', 1]]);
      const i = await api(page, 'workspace.get-billing-info', {'workspace-id': w2});
      assert.deepEqual([i.plan, i.seats.purchased, i.storage.limit, i['ai-credits'].allowance], ['solo', 1, 10 * GB, 25]);
      const preview = await api(page, 'workspace.preview-plan', {'workspace-id': w2, plan: 'teams'});
      // Half of $600 left, less half of $48 unused, plus 10% tax.
      assert.deepEqual([preview.when, preview['amount-due-cents']], ['now', 30360]);
      await api(page, 'workspace.confirm-switch-plan', {'workspace-id': w2, plan: 'teams'});
      assert.equal(item(subs[solo], 'price_team_year').quantity, 1);
      assert.equal((await api(page, 'workspace.get-plan-info', {'workspace-id': w2})).plan, 'teams');
      await api(page, 'workspace.downgrade-subscription', {'workspace-id': w2, plan: 'solo'});
      const phases = lastCall(`subscription_schedules/${Object.keys(schedules).at(-1)}`).form;
      assert.equal(phases['phases[1][items][0][price]'], 'price_solo_year');
      assert.equal((await api(page, 'workspace.get-billing-info', {'workspace-id': w2}))['pending-change'].plan, 'solo');
      await api(page, 'workspace.cancel-downgrade', {'workspace-id': w2});
    });

    await step('an ended trial is read-only, with "Choose a plan"; nothing is deleted', async () => {
      const w3 = (await api(page, 'workspace.create', {name: `Trial ${runId}`}))['workspace-id'];
      assert.equal((await devCall(ADMIN, 'platform.set-trial', {'workspace-id': w3, days: 0})).status, 200);
      const write = await tryApi(page, 'items.sync', {'workspace-id': w3, since: 0, items: [{'item-id': crypto.randomUUID(), 'parent-id': w3,
        'item-type': 'folder', data: '["^ "]'}]});
      assert.equal(write.status, 402);
      assert.equal(write.body.error, 'trial-ended');
      const mine = (await api(page, 'account.get-user')).workspaces.find(x => x['workspace-id'] === w3);
      assert.equal(mine['read-only?'], true);
      await page.goto(`${BASE}/?workspace=${w3}`);
      await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
      const notice = page.locator('[data-wc=plan-notice]');
      await notice.getByText('Your trial has ended.').waitFor();
      await notice.getByRole('button', {name: 'Choose a plan'}).click();
      await dialog.locator('[data-wc=trial-status]').getByText('Your trial has ended.').waitFor();
      await dialog.getByRole('button', {name: 'Choose Team'}).waitFor();
    });
  });
} finally {
  standin.close();
}
