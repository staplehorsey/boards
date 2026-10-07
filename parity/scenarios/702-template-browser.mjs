// The template browser opened from the board's Template tool, with no templates to
// list: the suggestions say there are none (for Boards, the file it is for), a
// search finds none and can be cleared, My boards (the user's own templates)
// explains how to make some, and the X closes it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('#template-browser-tool').click();
    await settle();
    await checkpoint('open', {doc: false});
    const search = page.locator('input[placeholder="Search templates"]');
    await search.fill('zzz');
    await settle();
    await checkpoint('search-none', {doc: false});
    await page.locator('button[aria-label="Clear Search"]').click();
    await settle();
    await page.getByRole('button', {name: 'My boards', exact: true}).click();
    await settle();
    await checkpoint('my-boards', {doc: false});
    await page.locator('button[aria-label="Close"]').click();
    await settle();
    await checkpoint('closed', {doc: false});
  }
};
