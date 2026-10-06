import {rest} from '../lib/ui.mjs';
// Detect shapes: with the toggle on, a stroke that is nearly a rectangle, an
// ellipse or a line becomes that shape; a scribble stays a stroke.
const stroke = async (page, points) => {
  await page.mouse.move(...points[0]);
  await page.mouse.down();
  for (let i = 1; i < points.length; i++) {
    const [a, b] = [points[i - 1], points[i]];
    const n = Math.max(2, Math.round(Math.hypot(b[0] - a[0], b[1] - a[1]) / 12));
    for (let j = 1; j <= n; j++) await page.mouse.move(a[0] + (b[0] - a[0]) * j / n, a[1] + (b[1] - a[1]) * j / n);
  }
  await page.mouse.up();
  await page.waitForTimeout(400);
  await page.keyboard.press('Escape');
  await page.keyboard.press('h');
};
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.locator('[aria-description="Detect shapes"]').first().click();
    await settle();
    await stroke(page, [[500, 300], [700, 305], [702, 420], [498, 418], [503, 298]]);
    await stroke(page, [[800, 300], [1000, 420]]);
    await stroke(page, [[902, 498], [985, 583], [897, 662], [818, 578], [903, 503]]);
    await stroke(page, [[300, 300], [330, 420], [400, 480], [520, 470], [600, 400], [580, 310], [480, 280], [330, 298]]);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1300, 900);
    await rest(page);
    await checkpoint('shapes');
    await page.keyboard.press('h');
    await settle();
    await page.locator('[aria-description="Detect shapes"]').first().click();
    await settle();
    await stroke(page, [[1100, 300], [1250, 330], [1180, 450], [1120, 380], [1260, 470]]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1300, 900);
    await rest(page);
    await checkpoint('scribble');
  }
};
