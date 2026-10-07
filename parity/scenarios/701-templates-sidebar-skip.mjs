import {SIDEBAR_PATH, enableTemplateSidebar, newEmptyBoard} from '../lib/templates.mjs';
// "Always show for new boards" in the template sidebar: unchecking it saves the
// setting (skip-board-templates) with the user, and the next new board opens
// without the sidebar.
export default {
  path: SIDEBAR_PATH,
  async run({page, checkpoint, settle, target}) {
    await enableTemplateSidebar(page, target);
    await newEmptyBoard(page, settle);
    await page.getByRole('checkbox', {name: 'Always show for new boards'}).click();
    await settle();
    await checkpoint('unchecked');
    await newEmptyBoard(page, settle);
    await checkpoint('next-board', {doc: false});
  }
};
