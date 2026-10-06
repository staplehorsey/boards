import {strict as assert} from 'node:assert';
import {drag, drawWith, rest} from '../lib/ui.mjs';
// A run of an elbow connector pinned by dragging its handle is let go again by
// a double click on the handle. Original: board.connector.state (WGg, PBd).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [680, 620], [780, 690]);
    await drawWith(page, settle, 'Connector', [550, 435], [730, 655]);
    await page.waitForTimeout(400);
    // The persisted document is transit JSON; the runs of the connector are the
    // maps of its "~:edges" vector, an automatic run having "~:c",true.
    const edges = async () => page.evaluate(() => {
      const text = JSON.stringify(window.__parity.document().data).replace(/\\/g, '');
      const m = text.match(/"~:edges",\[(.*?)\]\]/);
      return m ? m[1].split('],[') : [];
    });
    const pinned = (es) => es.filter((e) => !/,true/.test(e)).length;
    assert.equal(pinned(await edges()), 0, 'a fresh elbow connector has no pinned run');
    await drag(page, [640, 549], [640, 590], 12);
    await settle();
    assert.ok(pinned(await edges()) >= 1, 'dragging the handle pins the run');
    await checkpoint('pinned', {doc: false});
    await page.mouse.dblclick(640, 590);
    await settle();
    assert.equal(pinned(await edges()), 0, 'a double click on the handle lets the run go');
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('unpinned', {doc: false});
  }
};
