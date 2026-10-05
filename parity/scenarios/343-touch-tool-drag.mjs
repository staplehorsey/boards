import {rest} from '../lib/ui.mjs';
// A finger drags a tool from the toolbar onto the board, where it adds the
// object and starts editing it (d3f with b3f, c3f and $2f).
export default {
  async run({page, checkpoint, settle}) {
    const cdp = await page.context().newCDPSession(page);
    await cdp.send('Emulation.setTouchEmulationEnabled', {enabled: true, maxTouchPoints: 2});
    await page.waitForTimeout(500);
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await settle();
    // The pointer rests away from the navbar's toggle, which would reopen it.
    await page.mouse.move(700, 500);
    await settle();
    await page.waitForTimeout(500);
    const touch = (type, points) => cdp.send('Input.dispatchTouchEvent', {type, touchPoints: points.map(([x, y], id) => ({x, y, id}))});
    await touch('touchStart', [[42, 293]]);
    for (let i = 1; i <= 12; i++) await touch('touchMove', [[42 + i * 50, 293 + i * 10]]);
    await touch('touchEnd', []);
    await settle();
    await page.keyboard.type('Dropped');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('dropped', {doc: false});
  }
};
