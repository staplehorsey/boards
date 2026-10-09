// Found by parity/fuzz.mjs: editing a sticky's text and then opening another board left the edit
// marked in the store (board.input.state) with no editor on screen. Back on the board, the first
// press on that sticky was swallowed (the original does the same) and collaborators were still told
// it was being edited. Opening another item ends the edit.
import {settle as settleFor} from '../lib/harness.mjs';

const fuzz = page => page.evaluate(() => window.__parity.fuzz());

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(800, 450);
    await settle();
    await page.keyboard.type('abc');
    await settle();
    const {inputObject: sticky, selected: board} = await fuzz(page);
    if (!sticky) throw new Error('placing a sticky did not start editing it');
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Board', {exact: true}).first().click();
    await page.waitForFunction(id => window.__parity.fuzz().selected !== id, board);
    await settleFor(page);
    const after = await fuzz(page);
    if (after.inputObject) throw new Error(`still editing ${after.inputObject} after opening another board`);
    await page.locator('[id^=navbar]').getByText('Untitled board').first().click();
    await page.waitForFunction(() => window.__parity.objects().length > 0);
    await settle();
    // One press on the sticky selects it.
    await page.mouse.click(850, 600);
    await settle();
    const selected = (await fuzz(page)).viewports.flatMap(v => v.selected);
    if (!selected.includes(sticky)) throw new Error(`a press on the sticky did not select it: ${JSON.stringify(selected)}`);
    await checkpoint('selected');
  }
};
