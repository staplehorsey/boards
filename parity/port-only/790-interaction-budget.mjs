// Interaction budgets on a board of 200 notes (see parity/perf/: the same
// measurement, as a report, is parity/perf/interactions.mjs).
//
// The work an input does, counted in the development build: the reactions
// run (subscriptions, tracks, components' renders) and the components
// rendered per input event. Unlike frame times these don't depend on how busy
// the machine is, and they are what made interactions slow:
// - an idle board renders nothing (a resize observer loop rendered the pane
//   every frame);
// - a pointer move dragging 20 notes renders a few components and runs no
//   per-object or db-wide work it doesn't need (it rendered ~40 and ran ~400
//   reactions: the selection's views, the command menu and the contextbar
//   followed every move);
// - a keystroke in a note renders the editor and the selection, not the
//   contextbar's controls and the command menu (~100 renders a key before);
// - a zoom step renders the views that depend on the zoom, once each (the
//   zoom button with its tooltip rendered around its label).
// A drag is still one undo step, and the times are printed for the record.
import {VIEWPORT, settle as settlePage} from '../lib/harness.mjs';
import {stickyFixture} from '../perf/fixture.mjs';
import {instrument, cdpFor, dragPath, typeText, wheel, sleep} from '../perf/measure.mjs';

const BUDGET = {
  idleRenders: 0,
  drag: {rendersPerEvent: 10, reactionsPerEvent: 200},
  type: {rendersPerEvent: 20, reactionsPerEvent: 400},
  zoom: {rendersPerEvent: 24}
};
const SCALE = 0.5, TOP = 48;
const win = ({x, y, width, height}) => ({x: x * SCALE, y: y * SCALE + TOP, width: width * SCALE, height: height * SCALE});
const center = r => ({x: r.x + r.width / 2, y: r.y + r.height / 2});
const show = r => `${r.rendersPerEvent} renders and ${r.reactionsPerEvent} reactions per event (${r.events} events);` +
                  ` frames p95 ${r.frameP95} ms, input to paint p50 ${r.latP50} ms, main thread ${r.cpuPerEvent} ms per event`;

export default {
  async run({page: first}) {
    // A page of its own, booting from the generated board (the scenario's page has
    // its library in the browser's store already).
    const {fixture, layout} = stickyFixture(200, {x0: 200, y0: 200, scale: SCALE});
    const context = await first.context().browser().newContext({viewport: VIEWPORT, deviceScaleFactor: 1});
    try {
      await context.addInitScript(f => localStorage.setItem('boards.document.v1', f), fixture);
      await context.addInitScript(instrument);
      const page = await context.newPage();
      await budgets(page, layout, first.url());
    } finally {
      await context.close();
    }
  }
};

async function budgets(page, layout, url) {
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const settle = () => settlePage(page);
  await page.goto(url);
  await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 60000});
  await settle();
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await settle();
  const notes = await page.evaluate(() => window.__parity.objects().length);
  if (notes !== 200) throw new Error(`the board has ${notes} notes, not 200`);
  // The board's first drawing, then quiet (or 15 s, and the idle check fails).
  const idleWork = () => page.evaluate(async () => {
    window.__perf.start();
    await new Promise(r => setTimeout(r, 1500));
    return (await window.__perf.stop()).work;
  });
  for (let i = 0; i < 10 && (await idleWork()).renders > 0; i++);
  const cdp = await cdpFor(page);
  const failures = [];

  // Idle.
  const idle = await idleWork();
  console.log(`  idle: ${idle.renders} renders, ${idle.reactions} reactions in 1.5 s`);
  if (idle.renders > BUDGET.idleRenders) failures.push(`an idle board rendered ${idle.renders} components in 1.5 s`);

  // Dragging 20 notes: a box around the first two rows, then a drag.
  const note = i => win(layout[i]);
  const last = note(19);
  await page.mouse.move(note(0).x - 20, note(0).y - 20);
  await page.mouse.down();
  await page.mouse.move(last.x + last.width + 5, last.y + last.height + 5, {steps: 8});
  await page.mouse.up();
  await settle();
  const before = await page.evaluate(() => window.__parity.objects().map(o => o.rect));
  const from = center(note(0));
  const drag = await dragPath(page, cdp, from, {x: from.x + 400, y: from.y + 300}, {steps: 60});
  console.log(`  drag 20: ${show(drag)}`);
  if (drag.rendersPerEvent > BUDGET.drag.rendersPerEvent || drag.reactionsPerEvent > BUDGET.drag.reactionsPerEvent)
    failures.push(`dragging 20 notes: ${show(drag)}; budget ${JSON.stringify(BUDGET.drag)}`);
  await settle();
  const moved = await page.evaluate(() => window.__parity.objects().map(o => o.rect));
  const changed = moved.filter((r, i) => r.x !== before[i].x || r.y !== before[i].y).length;
  if (changed !== 20) failures.push(`the drag moved ${changed} notes, not 20`);
  // One undo step puts them all back.
  await page.keyboard.press('ControlOrMeta+z');
  await settle();
  const undone = await page.evaluate(() => window.__parity.objects().map(o => o.rect));
  const back = undone.filter((r, i) => r.x === before[i].x && r.y === before[i].y).length;
  if (back !== 200) failures.push(`one undo put back ${back} of 200 notes`);

  // Typing into a note.
  await page.keyboard.press('Escape');
  await page.mouse.click(1300, 900);
  await settle();
  const r = note(0);
  await page.mouse.dblclick(r.x + 30, r.y + 60);
  await settle();
  await sleep(400);
  await page.keyboard.press('ControlOrMeta+End');
  const type = await typeText(page, cdp, ' the quick brown fox jumps');
  console.log(`  typing: ${show(type)}`);
  if (type.rendersPerEvent > BUDGET.type.rendersPerEvent || type.reactionsPerEvent > BUDGET.type.reactionsPerEvent)
    failures.push(`typing into a note: ${show(type)}; budget ${JSON.stringify(BUDGET.type)}`);
  await settle();
  const typed = await page.evaluate(() => window.__parity.document().data.includes('the quick brown fox jumps'));
  if (!typed) failures.push('the typed text is not in the note');

  // Zooming (last: the notes' places change), a note selected: the views that depend
  // on the zoom render, the selection's handles among them, not the contextbar's
  // palette of swatches (59 renders a step before). with the wheel: the views that depend on the zoom render, one each.
  await page.keyboard.press('Escape');
  await page.mouse.click(1300, 900);
  await settle();
  const zoom = await wheel(page, cdp, {x: 700, y: 500}, {dy: -3, steps: 40, modifiers: 2});
  console.log(`  zoom: ${show(zoom)}`);
  if (zoom.rendersPerEvent > BUDGET.zoom.rendersPerEvent)
    failures.push(`zooming: ${show(zoom)}; budget ${JSON.stringify(BUDGET.zoom)}`);

  if (errors.length) failures.push(`page errors: ${errors.join(' | ')}`);
  if (failures.length) throw new Error(failures.join(' | '));
}
