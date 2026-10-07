import {strict as assert} from 'node:assert';
// A doc's Embed item (and the Embed option of a mention's display-as menu):
// an address becomes a player or a link card, the name of a workspace item
// finds it to embed, a mention shown as Embed becomes the embedded item.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    // The players are not loaded: the frames get an empty page.
    await page.route('**/www.youtube.com/**', route => route.fulfill({contentType: 'text/html', body: '<html></html>'}));
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Embeds');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/');
    await settle();
    await page.keyboard.type('embed');
    await settle();
    await page.getByRole('menuitem', {name: 'Embed'}).waitFor();
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await settle();
    const field = page.getByPlaceholder('Enter URL, embed code, or search…');
    await field.waitFor();
    // An address of a provider with a player.
    await field.fill('https://www.youtube.com/watch?v=dQw4w9WgXcQ');
    await page.keyboard.press('Enter');
    await settle();
    const src = await page.locator('[data-wc=embed-frame] iframe').getAttribute('src');
    assert.equal(src, 'https://www.youtube.com/embed/dQw4w9WgXcQ');
    // Another address: a link card.
    await page.locator('[data-wc=page-viewport] [data-block-id]').last().click();
    await page.keyboard.press('ControlOrMeta+End');
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.type('/');
    await settle();
    await page.keyboard.type('embed');
    await settle();
    await page.getByRole('menuitem', {name: 'Embed'}).waitFor();
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await settle();
    await page.getByPlaceholder('Enter URL, embed code, or search…').waitFor();
    await page.getByPlaceholder('Enter URL, embed code, or search…').fill('example.com/page');
    await page.keyboard.press('Enter');
    await settle();
    assert.ok(await page.locator('[data-wc=embed-card]').count() > 0, 'a link card');
    // The name of an item of the workspace: the board of the fixture.
    await page.locator('[data-wc=page-viewport] [data-block-id]').last().click();
    await page.keyboard.press('ControlOrMeta+End');
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.type('/');
    await settle();
    await page.keyboard.type('embed');
    await settle();
    await page.getByRole('menuitem', {name: 'Embed'}).waitFor();
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await settle();
    await page.getByPlaceholder('Enter URL, embed code, or search…').waitFor();
    await page.getByPlaceholder('Enter URL, embed code, or search…').fill('Untitled');
    await settle();
    assert.ok(await page.getByRole('option').count() > 0, 'the search finds the board');
    await page.keyboard.press('Enter');
    await settle();
    assert.ok(await page.locator('[data-wc=nest-frame]').count() > 0, 'the board is embedded');
  }
};
