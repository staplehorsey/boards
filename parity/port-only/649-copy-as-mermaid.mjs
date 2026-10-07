// "Copy as..." > "Mermaid" in the context menu puts a flowchart of the selected shapes and connectors on the clipboard.
import assert from 'node:assert/strict';
import {tool, drag} from '../lib/ui.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.context().grantPermissions(['clipboard-read', 'clipboard-write']).catch(() => {});
    await page.waitForTimeout(600);
    async function shape(from, to, text) {
      await tool(page, 'Diagram shapes');
      await drag(page, from, to);
      await page.waitForTimeout(400);
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    await shape([300, 300], [420, 360], 'Start');
    await shape([300, 500], [420, 560], 'Decide');
    await tool(page, 'Connector');
    await drag(page, [360, 358], [360, 502]);
    await page.waitForTimeout(400);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.mouse.click(360, 330, {button: 'right'});
    await settle();
    await page.getByText('Copy as…').hover();
    await settle();
    await page.getByText('Mermaid', {exact: true}).click();
    await settle();
    const text = await page.evaluate(() => navigator.clipboard.readText());
    assert.match(text, /^flowchart /, 'a flowchart: ' + text);
    assert.match(text, /Start/);
    assert.match(text, /Decide/);
    assert.match(text, /-->/, 'the connector is an edge: ' + JSON.stringify(text));
    assert.match(text, /classDef|style /, 'styles are written');
    await checkpoint('copied', {doc: false});
  }
};
