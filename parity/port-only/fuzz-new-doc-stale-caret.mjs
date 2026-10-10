// Found by parity/fuzz.mjs (docs mode): in a doc made while another was open, a Backspace at the
// start of the empty title took the caret the last edit left in the other doc (one caret for every
// editor), so what was typed next went into a block of that doc: a block without a tag in the new
// doc, under the other doc's block id. A selection in another editor forgets that caret.
const fuzz = page => page.evaluate(() => window.__parity.fuzz());

async function newDoc(page, settle) {
  await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
  await page.getByText('Doc', {exact: true}).first().click();
  await page.waitForFunction(() => window.__parity.fuzz().fileType === 'page' && document.activeElement?.closest('[data-wc=page-viewport]'));
  await settle();
}

export default {
  async run({page, checkpoint, settle}) {
    await newDoc(page, settle);
    await page.keyboard.type('First doc');
    await page.keyboard.press('Enter');
    await page.keyboard.type('First paragraph');
    await settle();
    const first = await fuzz(page);
    await newDoc(page, settle);
    await page.waitForFunction(id => window.__parity.fuzz().selected !== id, first.selected);
    await page.keyboard.press('Backspace');
    await settle();
    await page.keyboard.type('ab');
    await settle();
    const second = await fuzz(page);
    const title = await page.locator('[data-wc=page-viewport] [data-block-id]').first().innerText();
    if (title.replace(/[⁠​]/g, '').trim() !== 'ab') throw new Error(`the typing did not go into the new doc's title: ${JSON.stringify(title)}`);
    const bad = second.blocks.filter(b => !b.tag || !b.idx);
    if (bad.length) throw new Error(`blocks without a tag or idx: ${JSON.stringify(bad)}`);
    const shared = second.blocks.filter(b => first.blocks.some(f => f.id === b.id));
    if (shared.length) throw new Error(`the new doc has a block of the first doc: ${JSON.stringify(shared)}`);
    await checkpoint('typed');
  }
};
