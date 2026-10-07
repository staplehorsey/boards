// Pasting objects copied in FigJam: what the port makes of each sample (parity/fixtures/figma-*, the HTML FigJam
// writes with the nodes as a kiwi binary in a span) is what the reference makes of it: the objects' kinds,
// text, colors, sizes and where they lie to each other.
import {checkPastes} from '../lib/clipboard-apps.mjs';

export default {
  run: ctx => checkPastes(ctx, ['figma-basic', 'figma-shapes', 'figma-stickies', 'figma-text', 'figma-sections', 'figma-connectors', 'figma-tables', 'figma-code', 'figma-widgets', 'figma-bubbles', 'figma-drawings', 'figma-stamps', 'figma-components', 'figma-mindmap'])
};
