// Helpers for the template sidebar scenarios (7xx). The sidebar opens on an
// empty board for a user with the show-template-sidebar feature, which the
// original's server grants; locally nothing does, so the scenarios switch it
// on in the app state of either implementation (the reference needs ?debug=1
// for window.recovery).
export const SIDEBAR_PATH = '/?debug=1';

export async function enableTemplateSidebar(page, target) {
  if (target === 'reference') {
    await page.evaluate(() => window.recovery.evaluate(
      "$W.Kc(Vr, $W.Ie($W.l(Vr), localVector(['user','features','show-template-sidebar'].map(p=>$W.Id.F(p))), true))"));
  } else {
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      c.swap_BANG_(flow.app_db, db => c.assoc_in(db, c.vector(kw('user'), kw('features'), kw('show-template-sidebar')), true));
    });
  }
}

// The create-new modal's Enter makes a Board; the new, empty board opens
// (and with the feature on, the sidebar beside it).
export async function newEmptyBoard(page, settle) {
  await page.locator('[data-wc=create-new]').first().click();
  await settle();
  await page.keyboard.press('Enter');
  await settle();
  await page.waitForTimeout(600);
}
