// Semantic audit checks (docs/SEMANTIC-AUDIT.md): what goes out as Markdown or Mermaid and comes back.
// Each check names its finding and states what the original does, so some FAIL while the finding
// stands. Unlike the other port-only scenarios this one runs every check and reports all the failures
// at the end.
const leaf = (text, marks = '[]') => `{:text "${text}" :marks ${marks}}`;

export default {
  async run({page}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const failures = [];
    const check = async (id, what, test) => {
      try { const result = await test(); if (result !== true) failures.push(`${id}: ${what} (${result})`); }
      catch (e) { failures.push(`${id}: ${what}: ${String(e.message).split('\n')[0]}`); }
    };
    // The Markdown the blocks (written as EDN) are written as, and the blocks that Markdown reads back as (EDN text).
    const toMarkdown = edn => page.evaluate(source => {
      const C = $CLJS;
      return C.editor.core.model.ser.markdown.blocks__GT_markdown(C.cljs.reader.read_string(source));
    }, edn);
    const fromMarkdown = text => page.evaluate(t => {
      const C = $CLJS;
      return C.cljs.core.pr_str(C.editor.core.model.ser.mrkdwn.parse_blocks(t, C.cljs.reader.read_string('{:structure? true}')));
    }, text);

    await check('M1', 'three code lines are one fence', async () => {
      const text = await toMarkdown(`[{:tag :code-block :syntax :auto :leaves [${leaf('a')}]} {:tag :code-block :syntax :auto :leaves [${leaf('b')}]} {:tag :code-block :syntax :auto :leaves [${leaf('c')}]}]`);
      const fences = (text.match(/```/g) || []).length;
      return fences === 2 || `${fences} fence lines`;
    });
    await check('M2', 'a callout survives the round trip', async () => {
      const back = await fromMarkdown(await toMarkdown(`[{:tag :p :callout-level 1 :leaves [${leaf('careful')}]}]`));
      return /:callout-level 1/.test(back) || 'comes back as ' + back.slice(0, 100);
    });
    await check('M3', 'a divider survives the round trip', async () => {
      const back = await fromMarkdown(await toMarkdown('[{:tag :divider :leaves []}]'));
      return /:tag :divider/.test(back) || 'comes back as ' + back.slice(0, 100);
    });
    await check('M4', 'asterisks in text are not read as italic', async () => {
      const back = await fromMarkdown(await toMarkdown(`[{:tag :p :leaves [${leaf('2 * 3 * 4')}]}]`));
      return !/:i/.test(back) || 'read back as italic: ' + back.slice(0, 120);
    });
    await check('M5', 'a toggle keeps its kind', async () => {
      const text = await toMarkdown(`[{:tag :togglelist :leaves [${leaf('more')}]}]`);
      return !/^- more$/.test(text) || 'written as a bullet: ' + text;
    });
    await check('M6', 'an underlined run keeps its mark', async () => {
      const text = await toMarkdown(`[{:tag :p :leaves [${leaf('under', '[:u]')}]}]`);
      return text !== 'under' || 'written as plain text';
    });
    if (failures.length) throw new Error(failures.length + ' audit checks fail: ' + failures.join(' | '));
  }
};
