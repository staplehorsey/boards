#!/usr/bin/env node
// Builds fixture libraries by driving the reference app with real input, so
// fixtures are always documents the original produced. Re-run after changing.
//   node parity/fixtures/make.mjs
import {writeFile} from 'node:fs/promises';
import path from 'node:path';
import {ROOT, startTargets, launchBrowser, settle, VIEWPORT} from '../lib/harness.mjs';

const {reference} = await startTargets(['reference']);
const browser = await launchBrowser();

async function build(name, steps) {
  const context = await browser.newContext({viewport: VIEWPORT});
  await context.addInitScript(() => {
    let seed = 0x2545f491;
    Math.random = () => { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return (seed >>> 0) / 4294967296; };
  });
  const page = await context.newPage();
  await page.goto(reference.url + '/?parity=1');
  await page.waitForFunction(() => window.__parity?.ready());
  await settle(page);
  await steps(page);
  await settle(page);
  const snapshot = await page.evaluate(() => window.__parity.document());
  await writeFile(path.join(ROOT, 'parity/fixtures', name + '.json'), JSON.stringify(snapshot));
  await context.close();
  console.log('wrote fixture', name);
}

const place = async (page, tool, x, y, text) => {
  await page.locator(`[aria-description="${tool}"]`).click();
  await page.mouse.click(x, y);
  await settle(page);
  if (text) await page.keyboard.type(text);
  await page.keyboard.press('Escape');
  await settle(page);
};

// One board with representative diagram objects.
await build('basic', async page => {
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await page.locator('[aria-description="Diagram mode"]').click();
  await place(page, 'Sticky note', 320, 300, 'Fixture sticky');
  await place(page, 'Diagram shapes', 700, 300, 'Fixture shape');
  await page.keyboard.press('Escape');
  await place(page, 'Text', 420, 650, 'Fixture text');
  await page.mouse.click(1200, 900);
  await settle(page);
});

await browser.close();
reference.close();
