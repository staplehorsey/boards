import {SIDEBAR_PATH, enableTemplateSidebar, newEmptyBoard} from '../lib/templates.mjs';
// A new, empty board opens the "Start with a template" sidebar for a user with
// the show-template-sidebar feature; closing it with the X leaves the board.
// (Locally there are no templates to list: the sidebar shows its footer only.)
export default {
  path: SIDEBAR_PATH,
  async run({page, checkpoint, settle, target}) {
    await enableTemplateSidebar(page, target);
    await newEmptyBoard(page, settle);
    await checkpoint('open', {doc: false});
    await page.locator('button:has(svg use[href^="#close-20"])').last().click();
    await settle();
    await page.waitForTimeout(400);
    await checkpoint('closed', {doc: false});
  }
};
