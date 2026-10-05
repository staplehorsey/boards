import {place, rest} from '../lib/ui.mjs';
// Two fingers pan the board (I$g, N$g, O$g): the first 40px of travel only
// decide what the gesture is, then the board follows the fingers.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 700, 400);
    await page.mouse.click(1200, 850);
    await settle();
    const cdp = await page.context().newCDPSession(page);
    await cdp.send('Emulation.setTouchEmulationEnabled', {enabled: true, maxTouchPoints: 2});
    const touch = (type, points) => cdp.send('Input.dispatchTouchEvent', {type, touchPoints: points.map(([x, y], id) => ({x, y, id}))});
    await touch('touchStart', [[600, 700], [700, 700]]);
    for (let i = 1; i <= 12; i++) await touch('touchMove', [[600 + i * 10, 700 + i * 10], [700 + i * 10, 700 + i * 10]]);
    await touch('touchEnd', []);
    await settle();
    await rest(page);
    await checkpoint('panned', {doc: false});
  }
};
