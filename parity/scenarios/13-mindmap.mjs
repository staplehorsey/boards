// Place a mind map root with the keyboard shortcut and name it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(900, 600);
    await page.keyboard.press('m');
    await settle();
    await page.mouse.click(900, 600);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('root');
  }
};
