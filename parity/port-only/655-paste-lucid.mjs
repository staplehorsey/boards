// Pasting objects copied in Lucidchart: what the port makes of each sample (parity/fixtures/lucid-*, the HTML
// Lucidchart writes with the chart's objects as JSON in a span) is what the reference makes of it: the objects'
// kinds, text, colors, sizes and where they lie to each other.
import {checkPastes} from '../lib/clipboard-apps.mjs';

export default {
  run: ctx => checkPastes(ctx, ['lucid-basic', 'lucid-shapes', 'lucid-groups', 'lucid-lines', 'lucid-misc'])
};
