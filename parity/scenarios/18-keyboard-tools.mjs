// Tool and mode shortcuts: n selects the sticky tool, t the text tool,
// Escape returns to Select; w, shift-c and q switch modes.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(900, 600);
    await page.keyboard.press('n');
    await settle();
    await checkpoint('sticky-tool', {doc: false});
    await page.keyboard.press('t');
    await settle();
    await checkpoint('text-tool', {doc: false});
    await page.keyboard.press('Escape');
    await page.keyboard.press('w');
    await settle();
    await checkpoint('wireframe-mode', {doc: false});
    await page.keyboard.press('Shift+C');
    await settle();
    await checkpoint('card-mode', {doc: false});
    await page.keyboard.press('q');
    await settle();
    await checkpoint('diagram-mode');
  }
};
