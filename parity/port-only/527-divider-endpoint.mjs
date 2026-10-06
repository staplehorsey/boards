// A selected line has a handle at each end; dragging one moves that end only,
// and the other stays where it was.
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    await page.keyboard.press('l');
    await settle();
    await page.mouse.click(800, 400);
    await settle();
    const centers = () => page.evaluate(() => [...document.querySelectorAll('[data-wc="divider-endpoint-handle"]')]
      .map(g => { const r = g.getBoundingClientRect(); return [Math.round(r.x + r.width / 2), Math.round(r.y + r.height / 2)]; }));
    const before = await centers();
    if (before.length !== 2) throw new Error('expected two handles, got ' + JSON.stringify(before));
    const [from, to] = before;
    await page.mouse.move(to[0], to[1]);
    await page.mouse.down();
    await page.mouse.move(to[0] + 40, to[1] + 30, {steps: 4});
    await page.mouse.move(to[0] + 100, to[1] + 80, {steps: 4});
    await page.mouse.up();
    await settle();
    const after = await centers();
    const moved = after.map((c, i) => [c[0] - before[i][0], c[1] - before[i][1]]);
    if (after.length !== 2) throw new Error('handles after: ' + JSON.stringify(after));
    // The dragged end snaps (to guides and the grid), as in the original: a few px either way.
    const near = (a, b, tol = 3) => Math.abs(a - b) <= tol;
    const [a, b] = moved;
    if (!(near(a[0], 0) && near(a[1], 0))) throw new Error('the other end moved: ' + JSON.stringify(moved));
    if (!(near(b[0], 100, 8) && near(b[1], 80, 8))) throw new Error('the end did not follow: ' + JSON.stringify(moved));
  }
};
