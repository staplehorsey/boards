// The text of a component being edited looks as drawn: the label small and
// bold over a text input and a dropdown, the input's text in its box's padding.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, x, y] of [['Text input', 100, 120], ['Dropdown', 600, 120]]) {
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
      await page.mouse.click(1380, 740);
      await settle();
      await page.mouse.click(x + 10, y + 8);
      await settle();
      await page.locator('button[aria-description="Add label"]').first().evaluate(el => el.click());
      await settle();
      await page.keyboard.type('Email');
      await settle();
      await checkpoint('editing-' + name.replace(' ', '-').toLowerCase());
      await page.keyboard.press('Escape');
      await settle();
    }
  }
};
