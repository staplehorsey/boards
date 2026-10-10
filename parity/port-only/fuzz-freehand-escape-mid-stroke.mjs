// Found by parity/fuzz.mjs (board mode): a pen stroke whose tool goes (Escape) while it is still
// being drawn. Each move of the stroke read the tool's colour again, of a tool that was gone
// ("Doesn't support name: "). The stroke keeps the style it started with, as the original's
// placeholder does.
export default {
  async run({page, checkpoint, settle}) {
    const errors = [];
    page.on('pageerror', e => errors.push(String(e.message)));
    await page.mouse.move(640, 450);
    await page.keyboard.press('h');
    await settle();
    await page.mouse.move(500, 300);
    await page.mouse.down();
    await page.mouse.move(600, 380, {steps: 5});
    await page.keyboard.press('Escape');
    await page.mouse.move(700, 450, {steps: 5});
    await page.mouse.up();
    await settle();
    await page.mouse.move(760, 500, {steps: 3});
    await settle();
    if (errors.length) throw new Error('page errors: ' + errors.join(' | ').slice(0, 300));
    await checkpoint('drawn');
  }
};
