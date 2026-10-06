// In the card tools mode (shift-c) the letters pick a tool: a the card, s the
// stack, x the icon tool (the :kb-mode/task-tool list, main.js:498846).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    for (const [name, key] of [['card', 'a'], ['stack', 's'], ['icon', 'x']]) {
      await page.keyboard.press('Shift+C');
      await settle();
      await page.keyboard.press(key);
      await settle();
      await page.mouse.move(700, 500);
      await checkpoint(name, {doc: false});
      await page.keyboard.press('Escape');
      await settle();
    }
  }
};
