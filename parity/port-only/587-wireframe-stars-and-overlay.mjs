// Wireframe leftovers: a rating draws five star icons from the icon library; an overlay is dragged
// out from the press; the Text component offers the larger text sizes.
const docText = page => page.evaluate(() => Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n'));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const pick = async (name, x, y) => {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    };
    await pick('Stars', 300, 300);
    await page.mouse.move(1000, 850);
    await page.waitForTimeout(1000);
    await checkpoint('stars', {doc: false});
    const doc = await docText(page);
    if ((doc.match(/data-icon-name/g) || []).length < 1 && (doc.match(/shape-star/g) || []).length < 5) throw new Error('the rating draws no stars');

    // An overlay dragged from (500,500) to (700,650) starts at the press.
    await page.keyboard.press('e');
    await settle();
    await page.getByText('Overlay', {exact: true}).first().click();
    await settle();
    await page.mouse.move(500, 500);
    await settle();
    await page.mouse.down();
    await page.mouse.move(600, 580, {steps: 4});
    await page.mouse.move(700, 650, {steps: 4});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 850);
    await page.waitForTimeout(600);
    await checkpoint('overlay', {doc: false});
  }
};
