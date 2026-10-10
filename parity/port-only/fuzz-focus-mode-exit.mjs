// Found by parity/fuzz.mjs (docs mode): leaving a doc's focus mode by its exit button took the
// focus away from the editor (a press on the button focused it), so the next key (Shift+Tab) moved
// the focus through the page instead of outdenting. As in the original, a press on the button
// leaves the editor its focus.
export default {
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.activeElement?.closest('[data-wc=page-viewport]'));
    await page.keyboard.type('Focus');
    await page.keyboard.press('Enter');
    await page.keyboard.type('first line');
    await settle();
    await page.locator('[aria-description="Focus mode"], [aria-label="Focus mode"]').first().click();
    await settle();
    await page.locator('[aria-description="Exit focus mode"]').first().click();
    await settle();
    const inEditor = () => page.evaluate(() => !!document.activeElement?.closest('[data-wc=page-viewport] [contenteditable=true]'));
    if (!(await inEditor())) throw new Error(`leaving focus mode left the focus on ${await page.evaluate(() => document.activeElement?.tagName)}`);
    await page.keyboard.type(' more');
    await settle();
    const [first] = (await page.evaluate(() => window.__parity.fuzz())).blocks;
    if (!first.text.endsWith(' more')) throw new Error(`typing after leaving focus mode went elsewhere: ${JSON.stringify(first.text)}`);
    await checkpoint('back');
  }
};
