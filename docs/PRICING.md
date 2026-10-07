# Pricing for hosted Boards: costs, competitors, recommendation

Research date: **7 October 2026**. All prices are USD unless marked; EUR is
converted at **1 EUR = 1.17 USD** (an assumption, not a quoted rate).

This document keeps two kinds of statements apart:

- **[F] Fact:** taken from a cited page, with its link. Prices were read on
  2026-10-07 unless the line gives another date. Third-party aggregators are
  marked *(third-party)*: use them as a check, and confirm on the vendor's
  page before quoting them to customers.
- **[A] Assumption:** a modelling input or a judgment of mine. Every
  assumption is listed in one place (section 2.1) so it can be changed and
  the numbers rerun.

---

## Chosen pricing (approved 2026-10-07, revised the same day)

The aim is to be the "Kirkland" of shared diagramming: few plans,
everything included, low prices, no feature gates to upsell, and simple
billing. These replace the earlier plans outright (there are no users yet,
so nothing is grandfathered). The research behind the numbers follows this
section, from section 0 on.

| Plan | Price | Includes |
|---|---|---|
| **Trial** (hosted) | free for **14 days**, no card | Team features, trial-sized: **3 editors**, 5 GB, 25 AI credits. Then the workspace chooses Solo or Team, or turns **read-only** with "Choose a plan" prompts. Nothing is deleted. |
| **Solo** | **$48 a year** | one editor (viewers and commenters free), 10 GB, 25 AI credits a month, full history |
| **Team** | **$600 a year with 10 editor seats**; **+10 seats for $500 a year**, up to **250 seats** | seats go to any editor; viewers, commenters and guests are free and uncounted; SSO (OIDC and SAML); full history; **10 GB** and **25 AI credits a month per purchased seat**, pooled |
| **Enterprise** | contact us, above 250 seats | a custom plan a platform admin sets by hand (seats, storage, AI credits, price and a note), without Stripe |
| Extra AI credits | **$8 per 100**, one-time | kept until used; spent after the month's allowance |
| Extra storage | **$1.30 per 100 GB a month**, billed yearly with the plan ($15.60) | at cost plus a thin margin (below) |

Rules:

- A pack added mid-term is charged now, prorated to the renewal.
- Packs removed take effect at the renewal; the seats stay until then.
- An editor beyond the seats bought is refused with 402 `seat-limit`; admins see "Buy 10 more seats".
- AI credits: a Sonnet turn is 1 credit, Opus 2, Haiku 0.5. Turns on a workspace's own key (BYO) cost nothing.

**There is no hosted Free plan.** The editor is already free locally, in
the desktop app and when self-hosted, with every feature. A free hosted
tier would mostly subsidise storage and AI for people who never pay.

**Why this shape:**

- **Simple billing.** One yearly invoice per workspace, in packs of ten.
  Adding someone doesn't touch Stripe until a pack is full. There's no
  per-head proration on every invite, no monthly churn, and the Stripe fixed
  fee is paid once a year instead of twelve times. Customers buy a number
  they can budget ("Team, 30 seats") instead of a meter.
- **Capturing the mid-market.** Teams of 11-250 are what buys this kind of tool.
  - The first 10 seats cost $5 per seat a month; every pack after that costs
    $4.17. A 50-editor company pays $2,600 a year, about $4.33 per editor a
    month, which is less than half of Miro Business or Lucid Team.
  - With free viewers, a whole company can be in the workspace while only
    the people who draw take seats.
  - The 250-seat cap keeps self-serve for teams. Above it, the workspace is
    an Enterprise conversation (invoicing, SLA, custom limits) with a human,
    without a separate tier to maintain.
- **Value-provider, not upsell.** SSO, history and every feature are in
  every paid plan. The only things that scale with use are the two that
  cost us money with use, AI and storage, and their top-ups are priced at or
  near cost.

### Hosting basis: Hetzner (cheapest cloud) **[F]/[A]**

The service runs on Hetzner Cloud servers, a self-managed Postgres on a
Hetzner server (Hetzner has no managed Postgres), and Hetzner Object Storage
(S3-compatible) for uploads and backups.

**Prices, 2026-10-07** (EUR excluding VAT, DE/FI; USD at 1.17). Where only
third-party pages had the numbers, the row says so:

| Item | Price | Source |
|---|---|---|
| Cloud servers (after the 15 June 2026 repricing) | CX23 €5.49 (2 vCPU, 4 GB) and CAX11 €5.99 are listed "currently not available" since August 2026; CPX22 €19.49; CPX32 €35.99; CCX13 €42.99; CCX23 €85.99; CCX33 €138.49 | [wz-it, updated 2026-10-01](https://wz-it.com/en/blog/hetzner-price-increase-june-2026-cpx-ccx-alternatives/), [findstack](https://findstack.com/resources/hetzner-price-increase-2026), [privatedevops](https://privatedevops.com/news/hetzner-june-2026-cloud-price-increase-what-to-do) *(third-party)* |
| Traffic | 20 TB a month included per server in the EU; then €1 per TB | [kuberns, 2026-06-16](https://kuberns.com/blogs/hetzner-cloud-pricing/) *(third-party)*, [northflank](https://northflank.com/blog/hetzner-cloud-server-price-increases) |
| Backups | 20% of the server's price for 7 backup slots | [Hetzner billing FAQ](https://docs.hetzner.com/cloud/billing/faq/) |
| Snapshots, volumes, IPv4, load balancer | snapshots ~€0.012/GB-mo; volumes ~€0.052/GB-mo; primary IPv4 ~€2/mo; LB11 ~€5.39/mo | [kuberns](https://kuberns.com/blogs/hetzner-cloud-pricing/) *(third-party)* |
| Object Storage | €6.49/mo base, with 1 TB stored and 1 TB egress included; then €8.70 per TB-month stored and €1 per TB egress. Ingress, eu-central traffic and API calls free; billed per TB-hour. (One aggregator gives ~€0.023/GB, which we believe is wrong; the base and included quota are confirmed by Hetzner's docs.) | [sliplane, July 2026](https://sliplane.io/blog/cheap-object-storage-providers-europe) *(third-party)*; quotas: [Hetzner docs](https://docs.hetzner.com/storage/object-storage/overview/) |

**Stack and fixed monthly cost [A]:**

| Line | 100 seats | 1,000 seats | 10,000 seats |
|---|---|---|---|
| App servers (2+ for HA) | 2× CPX22: €39 | 2× CPX32: €72 | 4× CPX42 (assumed ~€70 each): €280 |
| Postgres (self-managed, with 20% backups; replica from 1k) | CPX22 + backups: €23 | 2× CCX23 + backups: €189 | 2× CCX33 + backups: €332 |
| Object storage (1 GB/seat) | €6.49 | €6.49 (1 TB included) | €85 (10 TB) |
| Load balancer, IPv4 | €11 | €15 | €31 |
| Egress (3 GB/seat) | inside the 20 TB/server | inside | inside (30 TB of 80 TB) |
| Email (Postmark), monitoring | $25 | $87 | $580 |
| **Fixed total** | **~$118** | **~$415** | **~$1,440** |

**Cost and margin per seat a month [A]**, with typical AI use from
section 1.4 ($0.66) and Stripe at ~3.6% plus 30¢ on one yearly invoice:

| | 100 seats | 1,000 seats | 10,000 seats |
|---|---|---|---|
| Infrastructure / seat | $1.18 | $0.42 | $0.14 |
| AI (typical) | $0.66 | $0.66 | $0.66 |
| Stripe (Team, yearly invoice, ~20 seats) | $0.16 | $0.16 | $0.16 |
| **Cost per seat** | **~$2.00** | **~$1.24** | **~$0.96** |

| Gross margin | 100 seats | 1,000 seats | 10,000 seats |
|---|---|---|---|
| Team base, 10 seats used ($5.00/seat) | **60%** | **75%** | **81%** |
| Team packs ($4.17/seat) | 52% | 70% | 77% |
| Team, a typical 50-editor company ($4.33/seat) | 54% | 71% | 78% |
| Solo ($4/mo) | 50% | 69% | 76% |
| Team, every seat using its full 25 credits (~$1.75) | 38% | 53% | 59% |

Seats bought but not filled (a pack holds up to 10 editors) only raise these
margins. They are lower than the per-editor plan the research proposed,
because a full pack costs $4.17 a seat instead of $6-8. They stay healthy
from ~300 seats on. That is the price of being the cheap, simple choice.
What would move them is AI use above the modelled turn cost (section 7); the
allowance and the $8 top-ups cap that exposure.

**The trial** costs about $1-2 per workspace: 14 days of infrastructure
share, and at most 25 AI credits (~$1.75). It pays for itself at a
conversion of ~3% to a $600 Team.

**Extra storage at cost.** For a 100 GB block a month:

| Part | Cost |
|---|---|
| Storage: €8.70/TB × 0.1 TB | $1.02 |
| Egress (30% of the stored data read back): 30 GB × €1/TB | $0.04 |
| Stripe: ~3.6%, no fixed fee because it rides on the plan's invoice | $0.05 |
| **Cost** | **~$1.10** |

At **$1.30 a month** ($15.60 a year, billed with the plan) the margin is
~15%.

**Per-payer cost accounting.** Each workspace's storage, egress, AI,
realtime and email use is metered in daily rollups. A unit-cost table turns
the meters into an estimated monthly cost, which the platform admin sets
against the workspace's revenue (docs/SERVER.md, "Usage and cost").

### Code

- `server/src/billing.rs`: the plans, the trial, `entitlement` (seats,
  storage, AI credits, read-only), Checkout, the webhook and
  `stripe-setup`.
- `server/src/billing_plans.rs`: plan changes, seat packs and storage blocks.
- `server/src/ai_credits.rs`: the AI allowance and bought credits.
- `platform.set-custom-plan` and `platform.set-trial` are the platform
  admin's.
- `stripe-setup` prints `STRIPE_PRICE_SOLO_ANNUAL`, `STRIPE_PRICE_TEAM`,
  `STRIPE_PRICE_TEAM_PACK`, `STRIPE_PRICE_AI_CREDITS` and
  `STRIPE_PRICE_STORAGE`.

---

## 0. Summary (the research's recommendation, before the chosen pricing above)

| Plan | Price | Who it's for |
|---|---|---|
| **Free** (hosted) | $0 | trying it out: keep today's limits (50 board objects/month, 10 MB files, 1 GB), plus 5 AI credits/month |
| **Solo** | **$60/year** (annual only; $5/month equivalent) | one person: unlimited boards, 10 GB, 20 AI credits/month |
| **Teams** | **$10/seat/month monthly, or $96/seat/year ($8/month)**, **3-seat minimum**; viewers are free | teams: SSO through Google, Microsoft or OIDC, private teams, 100 GB plus 10 GB per seat, 25 AI credits per seat per month (pooled) |
| **Enterprise** | contact us (guide price $15/seat/month, annual, 25-seat minimum) | SAML, custom domains, unlimited history, invoicing, SLA, data-region choice |
| **AI credits** | $10 for 100 extra credits (pooled, valid 12 months) | heavy AI use above the allowance |

- **Cost per paying seat** (managed infrastructure, typical AI use, Stripe
  included): **~$2.60 at 100 seats, ~$1.45 at 1,000, ~$1.25 at 10,000**.
  Fixed infrastructure costs **~$160/month at 100 seats, ~$410 at 1,000 and
  ~$2,200 at 10,000**.
- **Gross margin on Teams:** **~67-73% at 100 seats, ~82-84% at 1,000 and
  ~84-86% at 10,000**. If every workspace used its full AI allowance, the
  margin would still be ~67% or better at 1,000 seats and up.
- **Break-even:** infrastructure alone is covered at **~25-60 seats**. A
  $5k/month operating budget (part-time owner plus tools) is covered at
  **~700 seats**, and one full-time salary ($15k/month loaded) at **~2,100
  seats**.
- **The current $299/month flat Teams price is the biggest problem.** It
  costs 7x Miro for a 5-person team. With unlimited members and uncapped AI,
  a 500-seat workspace would cost more to serve than it pays (section 5.4).
- **Before launch, the AI chat has two cost fixes.** The panel defaults to
  Opus, and the Messages API calls don't use prompt caching. Making Sonnet
  5.5 the default and turning caching on cuts the cost of a turn from ~$0.21
  to ~$0.06-0.08 (section 1.4).

---

## 1. What the code says about cost

### 1.1 Realtime serving: measured (`perf/README.md`, `perf/results/runs.jsonl`)

**[F] (repo measurements)**. The test machine was a shared 4-core box under
heavy load from other work, so these numbers are upper bounds on cost.

| Measure | Value | Where |
|---|---|---|
| Memory per idle websocket | **16 KiB** (246 KiB before fix C) | perf README "Capacity, in short" |
| Memory per connection under load | 23-60 KiB at 500-5,000 viewers; 200-350 KiB per *editor* in editor-only runs | `kbPerConnection` in runs.jsonl |
| DB transactions per write | **2.4-2.9** (was ~95) | perf README; `commitsPerSec / writesPerSec` in runs.jsonl |
| CPU per write, quiet machine | `cmpE-e100-v10`: 127 writes/s used 24% of one core, so **~1.9 ms of CPU per write**, including fan-out and presence for 100 editors | runs.jsonl |
| One process | 100 editors at 127 writes/s with p50 ~20 ms; 5,000 viewers on one board at ~200-275 MB RSS | perf README |
| Bytes out | Presence is most of them. 50 editors and 2,000 viewers is ~100-550 MB/s inbound at the clients; a 5-person board is ~20 frames/s per client | perf README "Limits that remain" |

What this means for cost **[A]**: at the scales modelled here, the realtime
tier is not what costs money. Take 10,000 paying seats with 15% online at
the peak hour, half of them editing at 0.3 writes/s:

- that is **~225 writes/s**, about **0.4-0.5 of a core** at the measured
  1.9 ms/write;
- **~600 commits/s** on Postgres;
- **<100 MB** of socket memory.

Two app processes (for redundancy, now possible through LISTEN/NOTIFY) are
enough until well past 10k seats. The money goes to redundancy, managed
Postgres, email, AI and payment fees.

### 1.2 Storage and assets (`server/src/assets.rs`, `billing.rs`)

**[F] (repo)**:

- Uploads are written to **local disk** (`STORAGE_DIR`, default
  `data/assets`) and served by the app itself with
  `Cache-Control: private, max-age=31536000, immutable`. There is **no
  S3/R2 backend in the code**, although `docs/SERVER.md` mentions
  "S3-compatible".
- The largest file is 64 MB (`MAX_BYTES`).
- Plan limits:
  - free: 10 MB per file, 1 GB in all;
  - Solo: 10 GB storage;
  - Teams: no limit (`plan_features`).
- Board history (`item_log`) is kept `ITEM_LOG_RETENTION_DAYS` (default 90)
  for the whole server. It is not set per plan.
- Page snapshots (`snapshot.rs`) drive a headless browser over DevTools. They
  are optional and answer 501 without it.

What this means for cost **[A]**:

- Multi-process hosting needs a shared object store, so S3-compatible
  storage has to be built before the hosted service scales out. R2 is the
  cheapest fit, because its egress is free.
- Assets served through the app are bandwidth on the app hosts. On AWS that
  is $0.09/GB; on R2 behind Cloudflare it is free.
- Teams' unlimited storage should get a soft cap (recommended in section
  5.2).

### 1.3 AI usage (`server/src/ai.rs`, `server/src/ai_chat.rs`)

**[F] (repo)**:

- **Ideas** (`ai.generate-ideas`): `claude-sonnet-5-5`, `max_tokens` 1024,
  a prompt of a few hundred tokens.
- **Chat** (`ai.chat`): the model is chosen from `AI_MODELS`. The default
  list is **Opus 5.5 first** (the default), then Sonnet 5.5, then Haiku 4.5.
  - Each turn runs an agent loop of **up to 8 rounds** (`MAX_ROUNDS`). Every
    round resends the system prompt, the **~40 MCP tool definitions**
    (`mcp.rs`, `agent_more.rs`, `agent_mermaid.rs`: ~16k characters of
    schema source), the chat history (up to 40 messages and 200 saved
    turns) and the tool results so far.
  - A tool result can be up to **30,000 characters** (`result_text`).
  - `max_tokens` is 8192 per call, and up to 10 images go with each request.
  - **There is no `cache_control` anywhere**, so nothing is prompt-cached.
  - **Token usage isn't recorded**, so the AI can't be metered or capped
    today.

### 1.4 What one chat turn costs

**Model prices** **[F]** ([Anthropic pricing](https://platform.claude.com/docs/en/about-claude/pricing), read 2026-10-07; the claude-api skill's model table, cached 2026-09-25, agrees). Per million tokens:

| Model | Input | 5-min cache write | Cache read | Output |
|---|---|---|---|---|
| Claude Opus 5.5 (`claude-opus-5-5`) | $4 | $5 | $0.20 (0.05x) | $20 |
| Claude Sonnet 5.5 (`claude-sonnet-5-5`) | $2 | $2.50 | $0.20 | $10 |
| Claude Haiku 4.5 (`claude-haiku-4-5`) | $1 | $1.25 | $0.10 | $5 |

Also on that page: tool use adds 286 system-prompt tokens on Opus 5.5 and
Sonnet 5.5, and 496 on Haiku 4.5. The Batch API is 50% off, but it doesn't
fit an interactive chat.

**Tokens per turn** **[A]**, to be replaced with measured `usage` once it is
logged:

| Part | Tokens |
|---|---|
| Tool definitions, system prompt and tool-use prompt | ~6,600, sent again on every call |
| History | ~2,000 |
| The person's message | ~200 |
| Each round | ~1,000 output tokens (thinking, text, tool input) and ~3,000 tokens of tool results |
| A typical turn | **3 API calls** |

That is ~38k input tokens and ~3k output tokens per turn.

| Model | Today (uncached) | With auto-caching, first turn | With caching, follow-up within 5 min |
|---|---|---|---|
| Opus 5.5 | **$0.21** | $0.15 | $0.11 |
| Sonnet 5.5 | $0.11 | $0.076 | $0.057 |
| Haiku 4.5 | $0.053 | $0.038 | $0.028 |

**Monthly cost per AI-active user** (Sonnet 5.5 with caching, ~$0.07 a turn) **[A]**:

| Usage | Turns/month | Sonnet 5.5, cached | Opus 5.5, uncached (today's default) |
|---|---|---|---|
| Light | 10 | $0.70 | $2.10 |
| Typical | 25 | $1.75 | $5.30 |
| Heavy | 100 | $7.00 | $21.00 |
| Power | 300 | $21.00 | $63.00 |

Opus as the default with no cap could cost more than the seat earns. Sonnet
with caching, a monthly allowance and paid top-ups keeps AI at about 7-8% of
revenue. **Blended assumption:** 35% of seats use AI in a month, at 25 turns
each, which is **~$0.66 per seat per month**.

**Fixes before charging for AI** (no code is changed by this report):

1. Make the default `AI_MODELS=claude-sonnet-5-5=Sonnet 5.5,claude-haiku-4-5=Haiku 4.5,claude-opus-5-5=Opus 5.5`.
   This only changes the env.
2. Add top-level `cache_control: {type: "ephemeral"}` to `ask()` in
   `ai_chat.rs`. The tools and system prompt are already deterministic, so
   they cache.
3. Record `usage` (input, cache read, cache write and output tokens) for
   each call, and convert it to **credits**:
   - 1 credit is about one Sonnet turn (~$0.07);
   - Haiku costs 0.5 credit and Opus 2 credits;
   - an ideas call costs 0.1 credit.
4. Refuse a turn with 402 `ai-credits-exhausted` once the pool is empty.
   This is the same shape as `object-limit-reached`.

---

## 2. Serving cost model

### 2.1 Assumptions **[A]**

| Input | Value |
|---|---|
| Boards per seat | 20 boards of ~300 objects at ~1.6 KB each (the perf fixture), so ~10 MB live and ~50 MB in Postgres with 90 days of history and indexes |
| Uploads per seat | ~1 GB on average (Solo ~2 GB; free capped at 1 GB) |
| Active time | ~30 hours a month (1.5 h a day for 20 days); 15% of seats online at the peak hour |
| Collaboration | ~1/3 of active hours shared with others (presence traffic) |
| Egress per seat | ~3 GB a month (first loads ~1 MB gzipped per session, presence ~70 MB per collaborative hour, images) |
| Email | ~30 emails per seat per month (notifications, invitations, resets) |
| AI | 35% of seats active, 25 turns each, Sonnet 5.5 with caching (section 1.4) |
| Stripe | card, Billing pay-as-you-go, 25% of volume international |
| Mix | Teams invoices of 10 seats on average; 60% annual |

### 2.2 Unit prices used **[F]**

| Item | Price | Source |
|---|---|---|
| Fly Machines | shared-cpu-1x 2 GB $13.39/mo; performance-1x 2 GB $33/mo; performance-2x 2 GB $66/mo; volumes $0.15/GB-mo; egress $0.02/GB (NA/EU); Managed Postgres Basic ~$38/mo + $0.28/GB | [Fly pricing](https://docs.fly.io/about/pricing) |
| Hetzner Cloud (after the **15 June 2026** price rise, DE/FI, EUR excluding VAT) | CX23 €5.49, CAX11 €5.99, CAX41 €40.99, CCX13 €42.99, CCX23 €85.99, CCX33 €138.49. Dedicated vCPU (CCX/CPX) rose 2.1-2.75x; Arm (CAX) ~1.3x. Existing servers keep their price until rescaled | [privatedevops](https://privatedevops.com/news/hetzner-june-2026-cloud-price-increase-what-to-do), [wz-it](https://wz-it.com/en/blog/hetzner-price-increase-june-2026-cpx-ccx-alternatives/) *(third-party)* |
| Hetzner Object Storage | €4.99-6.49/mo base (sources differ) with 1 TB stored and 1 TB egress; then €8.70/TB-mo stored, €1/TB egress | [sliplane](https://sliplane.io/blog/cheap-object-storage-providers-europe) *(third-party)* |
| Neon Launch | $0.106/CU-hour (1 CU = 1 vCPU, 4 GB), $0.35/GB-mo; always-on 1 CU ~$77/mo | [jetadmin, 2026-09-26](https://www.jetadmin.io/blog/neon-pricing/) *(third-party; neon.com refused the fetch)* |
| Supabase | Pro $25/mo with a $10 compute credit; Small $15, Medium (4 GB) $60 | [jetadmin](https://www.jetadmin.io/blog/supabase-pricing-2026-guide-to-plans-limits-and-real-world-costs/) *(third-party; supabase.com refused the fetch)* |
| Crunchy Bridge | Hobby-0 $9, Hobby-2 $35, Standard-8 $140/mo | [costbench](https://costbench.com/software/database-as-service/crunchy-bridge/) *(third-party)* |
| Amazon RDS for PostgreSQL | db.m7g.large ~$123/mo on demand in us-east-1, single-AZ (Multi-AZ about doubles it) | [bytebase dbcost](https://www.bytebase.com/dbcost/rds/instance/db.m7g.large/) *(third-party)* |
| Amazon S3 | $0.023/GB-mo; egress $0.09/GB after 100 GB free | [filebase](https://filebase.com/blog/aws-s3-pricing-in-2026-what-youll-actually-pay/) *(third-party)* |
| Cloudflare R2 | $0.015/GB-mo; Class A $4.50/M, Class B $0.36/M; **free egress**; 10 GB free | [Cloudflare R2 pricing](https://developers.cloudflare.com/r2/pricing/) |
| Backblaze B2 | $6.95/TB-mo; free egress up to 3x storage, then $0.01/GB; free through Cloudflare | [Backblaze pricing](https://www.backblaze.com/cloud-storage/pricing) |
| Cloudflare CDN | Free plan, or Pro $20-25 per site per month | [blazingcdn](https://blog.blazingcdn.com/en-us/cloudflare-pricing-2026-free-pro-business-enterprise-explained) *(third-party)* |
| Postmark | $15/mo for 10k emails; ~$57 at 50k; ~$480-522 at 300k | [Postmark pricing](https://postmarkapp.com/pricing) |
| Amazon SES | $0.10/1k (à la carte). Since 21 July 2026, bundled plans cost $0.16-0.23/1k | [dev.to](https://dev.to/mr_manushukla/amazon-ses-pricing-plans-in-2026-essentials-vs-pro-vs-enterprise-and-when-a-la-carte-still-wins-1ohg) *(third-party)* |
| Resend | Pro $20/mo for 50k emails, $0.90/1k over | [Resend pricing](https://www.resend.com/pricing.md) |
| Stripe | 2.9% + 30¢ for US cards; Billing 0.7% pay-as-you-go; disputes $15; Tax Complete from $90/mo. The extra ~1.5% for international cards and 1% for currency conversion is the long-standing Stripe surcharge (the page says "plus additional percentages") | [Stripe pricing](https://stripe.com/pricing) |

### 2.3 Reference stack and fixed monthly cost **[A]**, built from the prices above

This is a managed stack: Fly.io for the app, managed Postgres, R2 for
uploads and backups, Cloudflare in front, and Postmark for email. On a
self-managed Hetzner stack the 10k-seat line drops to roughly **$600-700**:
2x CAX41, a CCX33 Postgres primary and replica, and Hetzner Object Storage.
The price is more ops work and the June 2026 price rise.

| Line | 100 seats | 1,000 seats | 10,000 seats |
|---|---|---|---|
| App processes (2+ for HA, LISTEN/NOTIFY) | 2x shared-cpu 2 GB: $27 | 2x performance-1x + a small worker: $79 | 4x performance-2x: $264 |
| Postgres (HA and PITR from 1k) | Supabase Pro + Small / Crunchy Hobby-2: $40 | Crunchy Standard-8 + storage: $155 | HA pair at roughly RDS Multi-AZ m7g.xlarge size, 0.5 TB: $700 |
| Object storage (1 GB/seat, R2) | $2 | $15 | $170 incl. ops |
| CDN | $25 | $25 | $250 (Business or extra rules) |
| Email (30/seat/mo) | Postmark $15 | Postmark $57 | Postmark ~$480 (SES ~$30-70) |
| Off-site backups (nightly dumps to R2 or B2) | $5 | $15 | $60 |
| Monitoring and logs | $30 | $50 | $200 |
| Identity (Zitadel for the Platform edition) | $13 | $13 | $66 |
| **Fixed total** | **~$157** | **~$410** | **~$2,190** |
| Egress (3 GB/seat at Fly $0.02/GB) | $6 | $60 | $600 (**$2,700 on AWS** at $0.09/GB) |

### 2.4 Cost per paying seat per month **[A]**

| | 100 seats | 1,000 seats | 10,000 seats |
|---|---|---|---|
| Infrastructure (fixed + egress) / seat | $1.63 | $0.47 | $0.28 |
| AI (typical, Sonnet cached) | $0.66 | $0.66 | $0.66 |
| Stripe (Teams annual; monthly is ~$0.43) | $0.32 | $0.32 | $0.32 |
| **Total per seat** | **~$2.60** | **~$1.45** | **~$1.25** |
| AI with **Opus uncached** (today's default) | +$1.20 | +$1.20 | +$1.20 |
| Infra on **AWS** (RDS, S3, CloudFront, egress) instead | ~+$1.50 | ~+$0.60 | ~+$0.35 |

**Customer sizes** (same assumptions):

| Customer | Size | Monthly cost to serve |
|---|---|---|
| Small | 3-seat Teams | ~$4-8, because the Stripe fixed fee and the fixed costs weigh more |
| Medium | 25 seats | ~$35-40 |
| Large | 250 seats | ~$300-350 |

Free users cost ~$0.02-0.05 each a month: a database share, up to 1 GB of
storage, and 5 AI credits used by few of them.

---

## 3. Competitors (current prices)

Prices are per paid member per month. "Annual" means billed yearly.

| Product | Free tier | Paid plans: annual / monthly | Minimum | AI | Source |
|---|---|---|---|---|---|
| **Miro** | 3 editable boards; 10 AI credits/mo per team | Starter $8 / $10; Business $20 / $25 (SSO, unlimited guests); Enterprise custom | Enterprise 30 members | 25 / 50 / 100+ credits per member per month | [miro.com/pricing](https://miro.com/pricing/); monthly prices from [casrai](https://www.casrai.org/guides/miro-pricing) *(third-party)* |
| **Figma / FigJam** | Starter: unlimited drafts; 150 AI credits/day, 500/mo | Professional: Full $16, Collab $3 (FigJam is in every paid seat); Organization: Full $55, Collab $5 (annual only); Enterprise: Full $90, Collab $5 | Org/Enterprise annual | 3,000-4,250 credits per Full seat per month, 500 per other seat | [figma.com/pricing](https://www.figma.com/pricing/) |
| **Mural** | 3 editable murals; view-only visitors | Team+ $9.99 / $12; Business $17.99 annual (SAML SSO, guests); Enterprise custom | — | included on paid plans | [mural.co/pricing](https://www.mural.co/pricing) |
| **Whimsical** | 50 board objects + 50 doc blocks per month; 7-day history; 10 AI credits | Pro $10; Business $20 (SAML); per editor, and the page shows the same figure for monthly | — | buy more credits | [whimsical.com/pricing](https://whimsical.com/pricing) |
| **Notion** | limited blocks for 2+ members; 10 guests; 7-day history; 5 MB files | Plus $10 (30-day history); Business $20 (AI agents and SSO included, 90-day history); Enterprise custom | — | full AI only on Business and up; Plus gets a trial | [notion.com/pricing](https://www.notion.com/pricing). Third-party pages give annual/monthly as $10/$12 and $20/$24 ([breeze](https://www.breeze.pm/articles/notion-ai-pricing)) |
| **Lucid (Lucidchart)** | 3 editable documents | Individual $7.95; Team $9/user | **Team: 3 users** | — | [costbench](https://costbench.com/software/diagramming/lucidchart/) *(third-party; lucid.app gave no content)* |
| **Excalidraw+** | free excalidraw.com | $6 annual / $7 monthly (raised Feb 2026) | — | "enhanced AI" | [costbench](https://www.costbench.com/changelog/excalidraw-price-increase-2026-02/) *(third-party; the vendor page refused the fetch)* |
| **tldraw** | tldraw.com is free | the SDK commercial licence is sold by quote ("from ~$6k/yr" per one database) | — | — | [tldraw.dev/pricing](https://tldraw.dev/pricing) (refused the fetch); [toolradar](https://toolradar.com/tools/tldraw/pricing) *(third-party)* |
| **AFFiNE** (OSS) | 10 GB, 3 members, 7-day history | Pro $6.75 annual (100 GB, 10 members); Team $10/seat annual (100 GB + 20 GB/seat); self-hosted Team $10/seat | — | **AI add-on $8.90/mo annual** | [affine.pro/pricing](https://affine.pro/pricing) |
| **Eraser** | 3 files, 3 AI diagrams | Starter $15 / $20; Business $45 / $60 (SAML) | — | 40 / 250 AI diagrams | [eraser.io/pricing](https://www.eraser.io/pricing) |
| **AppFlowy** (OSS) | 100 MB, 7 MB files, 7-day history | Pro $16 / $20 per member (unlimited storage, 90-day history) | — | bundled in Pro | [appflowy.com/pricing](https://appflowy.com/pricing) |
| **Penpot** (OSS) | Professional: free, up to 8 members, 10 GB | Unlimited $7/editor, **capped at $175/mo**; Enterprise $25/member; Private Server $50k/yr | — | — | [penpot.app/pricing](https://penpot.app/pricing) |
| **Outline** (OSS) | 30-day trial | **flat bands**: Starter $10/mo (1-10 members), Team $79 (11-100), Business $249 (101-200); SSO in every band | — | AI answers included | [getoutline.com/pricing](https://www.getoutline.com/pricing) |
| **Cal.com** (OSS) | 1 user, free forever | Teams $12/user annual (25% off monthly, so ~$16); Organizations $28 annual | — | — | [cal.com/pricing](https://cal.com/pricing) |
| **Plausible** (OSS) | none (trial); self-host CE | Starter $9, Growth $14, Business $19 at 10k pageviews; annual = 2 months free | — | — | [plausible.io](https://plausible.io/#pricing) |
| **Mattermost** (OSS) | self-hosted Team Edition | Professional ~$10/user, sold as prepaid **annual** seat licences; Enterprise by quote | annual | — | [mattermost.com/pricing](https://mattermost.com/pricing/); $10 from [larksuite](https://www.larksuite.com/en_us/blog/mattermost-pricing) *(third-party)* |

**What the market says** **[A]**, my reading of the table:

1. **The entry team tier is $8-10 annual and $10-12 monthly** (Miro Starter,
   Mural Team+, Whimsical Pro, Notion Plus, Lucid Team). **The business tier
   with SSO is $18-25.**
2. The annual discount is usually **17-20%**: Miro and Mural ~20%, Whimsical
   17%, Plausible "2 months free", Cal.com 25%.
3. **Viewers and guests are free nearly everywhere.** Figma charges a $3-5
   collab seat.
4. AI is a **monthly credit allowance per seat** (Miro, Figma, Whimsical,
   Eraser), a **higher tier** (Notion Business), or a **separate add-on**
   (AFFiNE $8.90).
5. Open-source peers price hosted plans **at or just below the incumbents'
   entry tier**: AFFiNE Team $10, Penpot $7 capped, Excalidraw+ $6. Outline
   and Penpot use **flat bands or caps** to stay friendly to small teams.

---

## 4. Methodology: how to price a cheaper open-source alternative

The principles below are **[F]** where a source is given. How they apply to
Boards is **[A]**.

1. **Value metric: per editor seat, with viewers free.**
   - **[F]** ProfitWell (Patrick Campbell, 6,000+ companies) found that
     companies pricing on a value metric have roughly **half the gross
     churn** and **10-25% more expansion** than those that differentiate
     only on features
     ([Paddle/ProfitWell Report](https://paddle.com/studios/shows/profitwell-report/value-metric-benchmarks)).
   - **[F]** Kyle Poyar's *2025 State of B2B Monetization* (240+ companies):
     pure seat pricing fell from 21% to 15% of companies, and **hybrid
     (subscription + usage/credits) rose from 27% to 41%**. 53% now bundle AI
     into the core product
     ([Growth Unhinged](https://www.growthunhinged.com/p/2025-state-of-b2b-monetization)).
   - **[A]** For a collaboration tool, the value grows with the people who
     *create*. Charge per editor, keep viewers and guests free so the
     product spreads, and meter AI with credits. That is the hybrid model.
     The code already separates `members` from `editors`
     (`workspace.get-member-stats`), and the Viewer role exists.
   - Per workspace (today's $299 flat) fails both ways. It prices out small
     teams, and it undercharges large ones while their AI costs grow with
     seats.
2. **Good / better / best:** Free → Solo → Teams → Enterprise.
   - **[A]** Keep three paid options at most.
   - Put **SSO through Google, Microsoft and OIDC in Teams**. Boards does
     this itself without an identity provider, so it is cheap to give.
     Charging for it ("the SSO tax") is the move open-source buyers resent.
   - Hold **SAML, custom domains, unlimited history, invoicing and an SLA**
     for Enterprise. Those carry real support cost and procurement value.
3. **Anchoring.**
   - **[A]** Teams at **$8 annual / $10 monthly** matches Miro Starter, Mural
     Team+ and Whimsical Pro.
   - It is **~60% below the tiers it actually matches on features**, which
     include SSO and AI: Miro Business ($20), Notion Business ($20),
     Whimsical Business ($20) and Mural Business ($17.99). That fits the
     brief of 40-60% below incumbents.
   - Going lower ($4-6) would signal "toy", leave no room for AI, and give
     up margin that buyers wouldn't reward. They choose open source for
     ownership and no lock-in, not for $2.
4. **Annual discount.**
   - **[F]** The common SaaS annual discount is 15-20%; Recurly's study of
     1,000+ SaaS companies found 16.7% ("2 months free") the most common
     (via [fungies.io](https://fungies.io/saas-pricing-mistakes-2026.md),
     summarising ProfitWell and Recurly; *third-party*).
   - **[A]** Use **20%** ($10 → $8) to match Miro and Mural. Solo is annual
     only: a single annual charge also absorbs Stripe's 30¢ fixed fee, which
     would be 10% of a $2.99 monthly charge.
5. **Seat minimum.**
   - **[F]** Lucid Team requires 3 users and Miro Enterprise 30.
   - **[A]** A **3-seat minimum on Teams** ($24/mo annual, $30/mo monthly)
     covers Stripe's fixed fee and support for each workspace. It also keeps
     Teams from being bought as a cheaper Solo.
6. **Fair billing.**
   - **[F]** Slack's fair billing policy stops charging for members inactive
     **over 28 days** and credits the prorated amount to the next bill
     ([Slack help](https://slack.com/help/articles/218915077-Slacks-fair-billing-policy)).
   - **[A]** Count billable seats as **editors (Member/Admin/Owner) active
     in the last 28 days**, true up on the monthly invoice, and credit
     annual plans at renewal.
   - This is a strong trust signal for an "honest" open-source vendor. It
     costs ~5-10% of seat revenue on large teams, which pricing at $8
     instead of $7 offsets.
   - Ship it in phase 2. Phase 1 counts all editor members.
7. **Free tier.**
   - **[F]** OpenView's 2022 product benchmarks put PLG companies' growth at
     about 2x sales-led ones, and freemium conversion is usually quoted at
     2-5% (via [getmonetizely](https://www.getmonetizely.com/articles/can-you-successfully-execute-product-led-growth-with-an-open-core-model);
     *third-party summary*).
   - **[A]** Keep a hosted free tier. It costs pennies per user (section
     2.4) and it is the funnel. Self-hosting is already free, so a hosted
     free tier gives away nothing that isn't free anyway.
   - Keep today's limits. They match Whimsical's: 50 objects/month, 10 MB
     files, 1 GB. Add 5 AI credits so people see the agent.
8. **Self-host vs hosted (open core).**
   - **[A]** Everything stays in the open-source server. The hosted service
     sells **operations**: backups, upgrades, uptime, email deliverability,
     SSO with no setup, AI with no API key, and a vendor to invoice.
   - Don't gate features in the self-hosted code.
   - Enterprise can add a paid **support or licence contract for
     self-hosters**, like AFFiNE's self-hosted Team at $10/seat or Penpot's
     Private Server.
9. **Gross-margin target.**
   - **[F]** KeyBanc/Sapphire's 2025 private SaaS survey puts median
     subscription gross margin in the low-to-mid 70s, and 70-80%+ is the
     usual target. AI-heavy products run lower, around 50-60%
     ([Sapphire/KeyBanc 2025](https://info.sapphireventures.com/2025-keybanc-capital-markets-sapphire-ventures-saas-survey);
     [stealthagents summary](https://stealthagents.com/research/startup-gross-margin-benchmarks-2026),
     *third-party*).
   - a16z argued as early as 2020 that AI products carry structurally lower
     margins ([TechCrunch on a16z, 2020-02-21](https://techcrunch.com/2020/02/21/do-ai-startups-have-worse-economics-than-saas-shops/)).
   - **[A]** Target **≥80% blended at 1,000+ seats**, AI top-ups at **≥40%**,
     and never below ~65% even if every allowance is used up.

---

## 5. Recommendation

### 5.1 Prices

| | Free | **Solo** | **Teams** | Enterprise |
|---|---|---|---|---|
| Price | $0 | **$60 / year**, annual only | **$10 / editor / month** monthly, or **$96 / editor / year** ($8/mo) | from ~$15 / editor / month, annual, contact us |
| Minimum | — | 1 member | **3 editors** | 25 editors |
| Billable | — | the owner | editors (Owner, Admin, Member). **Viewers and guests are free and unlimited** | editors |
| Annual discount | — | — | 20% | negotiated |
| vs. today | same limits | $2.99/mo → $5/mo equivalent, annual only | $299/mo flat → per seat | new |

### 5.2 What each plan includes **[A]**

| | Free | Solo | Teams | Enterprise |
|---|---|---|---|---|
| Members | 1 | 1 (`max_members` 1) | unlimited, billed per editor | unlimited |
| Boards, docs, tables, tasks | 50 new board objects a month (today's limit) | unlimited | unlimited | unlimited |
| Upload size / storage | 10 MB / 1 GB | 64 MB / **10 GB** (today) | 64 MB / **100 GB + 10 GB per editor**, pooled (today unlimited: add a soft cap) | custom |
| Guests and viewers | view and comment links | unlimited | unlimited, free | unlimited |
| Teams and private teams | — | — | yes | yes |
| History (time machine) | 7 days | 30 days | 90 days | unlimited |
| AI credits (1 ≈ one Sonnet chat turn; Opus 2, Haiku 0.5, ideas 0.1) | 5 / month | **20 / month** | **25 / editor / month, pooled** | 50 / editor, pooled |
| Extra AI | — | $10 per 100 credits | **$10 per 100 credits**, pooled, valid 12 months | contract |
| Sign-in | password | password, 2FA | password, 2FA, **Google/Microsoft/OIDC SSO**, join by email domain | **SAML** (Zitadel), SCIM later, enforced 2FA |
| Custom domain | — | — | — | yes |
| MCP and API tokens | yes | yes | yes | yes |
| Support | community | email | email, 2 business days | SLA, invoice billing, DPA, data-region choice |

Notes on the choices **[A]**:

- **Solo at $60/year** sits below Excalidraw+ ($72) and AFFiNE Pro ($81)
  and well below Miro Starter ($96). It stays above $50, where Stripe's
  fixed fee and support time start to eat the margin.
- **20 credits/month** is enough for a person to rely on the agent. If all
  of it is used, the worst-case cost is $1.50 a month.
- **25 pooled credits per Teams editor** covers the modelled typical use of
  ~9 per seat. The pool means a few AI-heavy people in a team don't hit a
  wall.
- **Top-ups at $10 per 100 credits** cost $5.50-7.50 to serve, a 25-45%
  margin. Put them above $10 per 100 if measured `usage` shows turns are
  heavier than modelled. **Measure for a month before publishing the credit
  price.**
- **Per-plan history** needs code. `ITEM_LOG_RETENTION_DAYS` is server-wide
  today. Until that's built, keep 90 days for everyone and drop the history
  row from the price page.

### 5.3 Expected gross margin

Gross margin = (revenue − infrastructure, AI and Stripe) / revenue. It
excludes support and salaries. Costs come from section 2.4. The "AI at
allowance" row assumes every seat uses its full allowance.

| | 100 seats | 1,000 seats | 10,000 seats |
|---|---|---|---|
| Teams, annual ($8) | 67% | 82% | 84% |
| Teams, monthly ($10) | 73% | 84% | 86% |
| Solo ($5/mo equivalent) | 50% | 73% | 77% |
| Teams annual, AI at allowance | 52% | 67% | 69% |
| **Blended (60% annual Teams, 40% monthly, 15% of seats Solo)** | **~68%** | **~82%** | **~85%** |

At 100 seats the margin is below target only because ~$160 of fixed
infrastructure is spread over few seats. This is expected and solves itself
by ~300 seats. Leave Opus as the default with no cache and no meter, and
every row drops by about 12-15 points.

### 5.4 Why not keep $299/month flat

- **5-person team:** pays $299 for something Miro sells for $40-50. Almost
  every small team will leave or buy Solo instead.
- **37 seats:** $299 is $8 a seat, the break-even point with the
  recommendation.
- **500 seats:** $0.60 a seat. With typical AI use alone (~$0.66 per seat)
  plus infrastructure and Stripe, the workspace loses money.

If the owner wants a flat option for open-source reasons (Outline and Penpot
do this), offer one as a **cap**, not a band. For example: "Teams: $8/editor,
never more than $400/month up to 100 editors." That keeps Penpot's goodwill
without the small-team penalty.

### 5.5 Break-even **[A]**

Contribution per paying seat ≈ blended revenue ~$8.20 (85% Teams at $8.80
blended, 15% Solo at $5) − variable cost ~$1.10 (AI, Stripe, storage and
egress) ≈ **$7.10 a month**.

| Monthly cost to cover | Paying seats to break even |
|---|---|
| Infrastructure only (~$160 → $410) | **~25-60** |
| Infrastructure + tools + a part-time owner (~$5k) | **~700** (e.g. 70 teams of 10) |
| One full-time engineer, loaded (~$15k) | **~2,100** |
| A small company: 2 people + support (~$35k) | **~4,900** |

At an assumed 3% conversion of hosted free workspaces, and ~10 seats per
converting team, 700 paying seats means ~2,300 free workspaces feeding the
funnel.

---

## 6. Mapping onto the code (`server/src/billing.rs`, `billing_plans.rs`, `config.rs`)

What is there today **[F] (repo)**:

- `PLANS = [("solo", "Boards Solo", 299), ("teams", "Boards Teams", 29900)]`
  gives monthly cents. `boards-server stripe-setup` creates a product per
  plan, with a monthly price and a yearly one at `cents * 10`. It prints
  `STRIPE_PRICE_SOLO`, `STRIPE_PRICE_SOLO_ANNUAL`, `STRIPE_PRICE_TEAMS` and
  `STRIPE_PRICE_TEAMS_ANNUAL`.
- `price_id(plan, interval)` reads those four variables.
  `workspace.get-billing-info` lists only the prices that are configured.
  A plan with no price for an interval answers "isn't offered by the {interval}".
- Checkout sends `line_items[0][quantity] = 1`. Upgrades and downgrades
  replace `items[0][price]` without a quantity. `Sub.amount` already
  multiplies by `quantity`.
- `max_members`: Solo 1, Teams unlimited. Viewers count as members
  (`member_count`).
- `plan_info` reports each plan's `price-cents` with `"interval": "month"`.
- The comments and docs say "$2.99" and "$299" in `billing.rs`,
  `docs/SERVER.md` and `docs/EDITIONS.md`.

### 6.1 Stripe objects to create

| Product | Price | Env variable | Change |
|---|---|---|---|
| Boards Solo | **$60.00 / year**, recurring yearly, `unit_amount` 6000 | `STRIPE_PRICE_SOLO_ANNUAL` | **new price id** (replaces the $29.90/yr one) |
| Boards Solo | monthly | `STRIPE_PRICE_SOLO` | **leave unset**. That makes Solo annual-only with no code change; archive the old $2.99 price in Stripe |
| Boards Teams | **$10.00 per seat / month**, `unit_amount` 1000, `recurring[usage_type]=licensed` | `STRIPE_PRICE_TEAMS` | **new price id** (replaces the $299 one) |
| Boards Teams | **$96.00 per seat / year**, `unit_amount` 9600 | `STRIPE_PRICE_TEAMS_ANNUAL` | **new price id** (replaces the $2,990/yr one) |
| Boards AI credits *(phase 2)* | **$10.00** one-time for 100 credits | `STRIPE_PRICE_AI_CREDITS` (new variable) | new: a Checkout in `payment` mode; the webhook adds credits |
| Enterprise | none: Stripe invoices or quotes by hand, or comp the plan through `platform.comp-plan` | — | — |

Old subscriptions on the $299 price stay as they are until migrated.
`plan_of_price` only recognises the configured ids, and otherwise falls back
to `metadata[plan]`, so existing customers keep working. Grandfather them,
or move them at renewal with a subscription schedule (the downgrade code path
already builds one).

### 6.2 Code changes the prices need (for a later PR; none made here)

1. **`PLANS`**: Solo 500 (shown as $5/mo equivalent) or annual cents of
   6000; Teams 1000. **`setup()`**: make the yearly price explicit per plan
   (Solo 6000, Teams 9600) instead of `cents * 10`, and skip Solo's monthly
   price.
2. **Per-seat quantity**:
   - `checkout()` sends `quantity = max(3, billable_editors)`.
   - Add a sync, `subscription_items/{item}` with `quantity` and
     `proration_behavior=create_prorations` (or `always_invoice` for
     annual), when an editor is added, removed or changes role (in
     `workspaces.rs` invite, accept, role change and removal).
   - Upgrades and downgrades in `billing_plans.rs` carry the quantity on
     `items[0]`.
   - `plan_info` adds `"per-seat": true`, `"min-seats": 3` and
     `"billable-seats"`.
3. **Billable seats** = members whose role is not Viewer (see
   `get-member-stats`'s `editors`). Fair billing later adds "active in the
   last 28 days".
4. **Teams storage**: `plan_features("teams")` gets
   `attachment-storage-limit = 100 GB + 10 GB × seats` (computed in
   `upload_limits`).
5. **AI credits**:
   - store `usage` from each `ask()` / `generate_ideas` call;
   - add a monthly `ai_credits` pool per workspace (plan allowance plus
     purchased);
   - answer 402 `ai-credits-exhausted`;
   - expose the pool in `limits`.
   - Also add `cache_control` to `ask()` and change the default `AI_MODELS`
     order (section 1.4).
6. **S3-compatible asset storage** (R2) before the hosted service runs more
   than one process. Serve assets from it, or through Cloudflare, rather
   than through the app.
7. **Docs**: update the prices in `billing.rs`'s header comment,
   `docs/SERVER.md` ("Billing (Stripe)", "Plans and limits") and
   `docs/EDITIONS.md` (Platform).

---

## 7. Risks and what to measure first

- **AI tokens per turn.** This is the largest uncertainty, ±50%.
  - Log `usage` for a month, then set the credit price and allowances.
  - Run `count_tokens` on the real tool list to replace the ~6.6k-token
    estimate.
  - Opus 5.5 always thinks, and its effort defaults to `medium`.
    `ai_chat.rs` sets no effort level. Setting `output_config.effort` to
    `low` or `medium` for chat is another lever.
- **Hetzner's June 2026 price rise** shrank the gap between self-managed and
  managed hosting for dedicated-vCPU machines (2-2.75x). Arm CAX machines
  rose only ~1.3x and still suit the Rust server.
- **Egress on AWS** costs 4.5x Fly's per GB, and R2 egress is free. Keep
  uploads and snapshots on R2, or on B2 behind Cloudflare.
- **Several prices come from third-party pages** (marked above) because the
  vendors' own pages refused automated fetches: Neon, Supabase, Lucid,
  Excalidraw+, tldraw. Check them by hand before publishing comparison
  copy.
