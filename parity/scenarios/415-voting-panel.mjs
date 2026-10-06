import {rest} from '../lib/ui.mjs';
// The All tools menu offers Voting, which opens the panel that starts a
// session; choosing a count lights the counts up to it. (Starting needs the
// server: the reference does nothing locally.)
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="All tools"]').first().click();
    await settle();
    await checkpoint('menu', {doc: false});
    await page.getByText('Voting', {exact: true}).first().click();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('panel', {doc: false});
    await page.mouse.click(1166, 187);
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('three', {doc: false});
  }
};
