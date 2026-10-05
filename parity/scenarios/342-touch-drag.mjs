import {place, rest} from '../lib/ui.mjs';
// One finger acts as the mouse (hOf: touchstart, touchmove and touchend are
// replayed as mousedown, mousemove and mouseup): dragging a sticky note
// moves it, and dragging on the empty board draws a selection rectangle.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 700, 400);
    await page.mouse.click(1200, 850);
    await settle();
    const cdp = await page.context().newCDPSession(page);
    await cdp.send('Emulation.setTouchEmulationEnabled', {enabled: true, maxTouchPoints: 2});
    const touch = (type, points) => cdp.send('Input.dispatchTouchEvent', {type, touchPoints: points.map(([x, y], id) => ({x, y, id}))});
    await touch('touchStart', [[700, 400]]);
    for (let i = 1; i <= 10; i++) await touch('touchMove', [[700 + i * 15, 400 + i * 10]]);
    await touch('touchEnd', []);
    await settle();
    await rest(page);
    await checkpoint('moved', {doc: false});
    await touch('touchStart', [[300, 600]]);
    for (let i = 1; i <= 10; i++) await touch('touchMove', [[300 + i * 40, 600 + i * 20]]);
    await touch('touchEnd', []);
    await settle();
    await rest(page);
    await checkpoint('marquee', {doc: false});
  }
};
