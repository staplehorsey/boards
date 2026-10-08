// Records what the reference makes of a pasted clipboard fixture:
//   CLIP=excalidraw-mixed TARGET=reference node parity/explore.mjs parity/fixtures/record-clip.mjs
// prints the summary; save it as parity/fixtures/<name>.expected.json.
import {readFixture, pasteClip, summarize} from '../lib/clipboard-apps.mjs';
import {items} from '../lib/doc.mjs';

export default async ({page, objects}) => {
  const {clip} = readFixture(process.env.CLIP);
  await pasteClip(page, clip);
  await page.waitForTimeout(Number(process.env.WAITMS || 2500));
  const os = await objects();
  console.log('SUMMARY ' + JSON.stringify(summarize(os.map(o => o.data), await items(page))));
};
