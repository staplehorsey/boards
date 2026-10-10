// The doc editing cases of parity/doc-keys.mjs and port-only 770-doc-editing-keys: keys played in a
// new doc whose title is "T" (typed, then Enter), and after each the blocks and the selection the
// reference build shows (parity/lib/doc-editor.mjs readDoc: blocks by element, text, quote depth,
// callout, left padding and checked state; the selection as [block index, offset]). Recorded from
// the reference (`node parity/doc-keys.mjs --target reference --record` prints them again).
export const CASES = [
  {name: "bs-heading", steps: [
    {"type": "# Head", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "THead"}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 1], "focus": [0, 1]}},
  ]},
  {name: "bs-li-start", steps: [
    {"type": "- item", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "item"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "bs-li-empty-nested", steps: [
    {"type": "- a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Tab", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "", "pad": 52}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "p", "text": "", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "bs-p-merge", steps: [
    {"type": "one", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "two", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 3], "focus": [2, 3]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "onetwo"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
  ]},
  {name: "del-p-merge", steps: [
    {"type": "one", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "two", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 3], "focus": [2, 3]}},
    {"press": "ArrowUp", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "End", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Delete", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "onetwo"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
  ]},
  {name: "enter-mid", steps: [
    {"type": "abcd", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abcd"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "ArrowLeft", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abcd"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "ArrowLeft", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abcd"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 2], "focus": [1, 2]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "ab"}, {"tag": "p", "text": "cd"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "enter-start-heading", steps: [
    {"type": "# Head", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "enter-end-heading", steps: [
    {"type": "# Head", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "Head"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "quote-enter-enter", steps: [
    {"type": "> q", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
  ]},
  {name: "quote-bs", steps: [
    {"type": "> q", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "code-enter", steps: [
    {"type": "```a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "b", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "b", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "b", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "b", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [4, 0], "focus": [4, 0]}},
  ]},
  {name: "code-bs", steps: [
    {"type": "```a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "tab-p", steps: [
    {"type": "para", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Tab", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Shift+Tab", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
  ]},
  {name: "title-enter-mid", steps: [
    {"press": "ArrowUp", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
    {"press": "ArrowRight", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 1], "focus": [0, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "p-bs-into-title", steps: [
    {"type": "para", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "Tpara"}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 1], "focus": [0, 1]}},
  ]},
  {name: "arrow-up-down", steps: [
    {"type": "one", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "two two", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 7], "focus": [2, 7]}},
    {"press": "ArrowUp", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "ArrowDown", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 7], "focus": [2, 7]}},
    {"press": "ArrowDown", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
  ]},
  {name: "select-all", steps: [
    {"type": "one", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "two", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 3], "focus": [2, 3]}},
    {"press": "ControlOrMeta+a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 3]}},
    {"press": "ControlOrMeta+a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [3, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
  ]},
  {name: "shift-enter", steps: [
    {"type": "one", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Shift+Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"type": "two", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one\ntwo"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 6], "focus": [1, 6]}},
  ]},
  {name: "check-enter-empty", steps: [
    {"type": "[] a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26, "checked": false}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26, "checked": false}, {"tag": "li", "text": "", "pad": 26, "checked": false}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26, "checked": false}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "ol-continue", steps: [
    {"type": "1. a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "b", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "li", "text": "", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
    {"press": "Tab", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "li", "text": "", "pad": 52}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
    {"type": "c", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "li", "text": "c", "pad": 52}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 1], "focus": [3, 1]}},
  ]},
  {name: "undo-type", steps: [
    {"type": "hello", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "hello"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 5], "focus": [1, 5]}},
    {"press": "ControlOrMeta+z", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 1], "focus": [0, 1]}},
    {"press": "ControlOrMeta+Shift+z", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "hello"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 5], "focus": [1, 5]}},
  ]},
  {name: "undo-heading", steps: [
    {"type": "# H", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "H"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "ControlOrMeta+z", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "ControlOrMeta+z", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "#"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 2], "focus": [1, 2]}},
  ]},
  {name: "enter-start-li", steps: [
    {"type": "- item", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "", "pad": 26}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "", "pad": 26}, {"tag": "li", "text": "xitem", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "enter-start-ol", steps: [
    {"type": "1. item", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "", "pad": 26}, {"tag": "li", "text": "item", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "", "pad": 26}, {"tag": "li", "text": "xitem", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "enter-start-h", steps: [
    {"type": "## Head", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h3", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h3", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "h3", "text": "Head"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "h3", "text": "xHead"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "enter-start-quote", steps: [
    {"type": "> q", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": "xq", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "enter-start-p", steps: [
    {"type": "para", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": "para"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": "xpara"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "enter-start-title", steps: [
    {"press": "ArrowUp", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": ""}, {"tag": "p", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": ""}, {"tag": "p", "text": "xT"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "enter-mid-title", steps: [
    {"press": "ArrowUp", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
    {"press": "End", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 1], "focus": [0, 1]}},
    {"press": "ArrowLeft", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 0], "focus": [0, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": ""}, {"tag": "p", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "enter-empty-quote", steps: [
    {"type": "> q", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "q", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": "x", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 1], "focus": [3, 1]}},
  ]},
  {name: "enter-empty-code", steps: [
    {"type": "```a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [3, 0], "focus": [3, 0]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": "x"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "bs-start-check", steps: [
    {"type": "[] item", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26, "checked": false}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "item", "pad": 26, "checked": false}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "item"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "bs-heading-after-empty", steps: [
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "# H", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "h2", "text": "H"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "h2", "text": "H"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "H"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "bs-quote-second", steps: [
    {"type": "> a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a", "quote": 1, "pad": 16}, {"tag": "p", "text": "", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "b", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a", "quote": 1, "pad": 16}, {"tag": "p", "text": "b", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a", "quote": 1, "pad": 16}, {"tag": "p", "text": "b", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "ab", "quote": 1, "pad": 16}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "bs-code-second", steps: [
    {"type": "```a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "b", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "b", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "a", "pad": 8}, {"tag": "code", "text": "b", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "code", "text": "ab", "pad": 8}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "bs-indented-p", steps: [
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "x"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Tab", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "x", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Home", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "x", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "x"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
  ]},
  {name: "bs-empty-p", steps: [
    {"type": "a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "del-end-li", steps: [
    {"type": "- a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "b", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
    {"press": "ArrowUp", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "End", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "li", "text": "b", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Delete", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "ab", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "tab-li-first", steps: [
    {"type": "- a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "Tab", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 52}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "md-hr-dash", steps: [
    {"type": "--", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "—"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"type": "-", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "div", "text": ""}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "md-quote2", steps: [
    {"type": ">> a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a", "quote": 2, "pad": 32}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "md-check-x", steps: [
    {"type": "[x] a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26, "checked": true}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "md-h4", steps: [
    {"type": "#### a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h4", "text": "a"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "mod-enter-check", steps: [
    {"type": "[] a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26, "checked": false}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"press": "ControlOrMeta+Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "a", "pad": 26, "checked": true}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "slash-escape", steps: [
    {"type": "/", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Escape", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "/"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
    {"type": "y", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "/y"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 2], "focus": [1, 2]}},
  ]},
  {name: "slash-erase", steps: [
    {"type": "/qq", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"press": "Backspace", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 1], "focus": [0, 1]}},
    {"type": "z", "blocks": [{"tag": "h1", "text": "Tz"}, {"tag": "p", "text": ""}], "selection": {"anchor": [0, 2], "focus": [0, 2]}},
  ]},
  {name: "slash-heading", steps: [
    {"type": "/hea", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"type": "H", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h2", "text": "H"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
  {name: "slash-in-text", steps: [
    {"type": "a/b", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a/b"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
  ]},
  {name: "md-bullet-star", steps: [
    {"type": "* bul", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "li", "text": "bul", "pad": 26}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
  ]},
  {name: "inline-marks", steps: [
    {"type": "a `co` and *b*!", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a co and b!", "marked": "code:co|b:b"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 11], "focus": [1, 11]}},
    {"type": " _i_ ~s~", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a co and b! i s", "marked": "code:co|b:b|i:i"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 15], "focus": [1, 15]}},
  ]},
  {name: "inline-after-word", steps: [
    {"type": "a*b* c", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a*b* c"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 6], "focus": [1, 6]}},
  ]},
  {name: "symbols", steps: [
    {"type": "a -> b -- c => d", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "a → b — c ⇒ d"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 13], "focus": [1, 13]}},
  ]},
  {name: "command-menu-escape", steps: [
    {"type": "abc", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abc"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Control+k", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abc"}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Escape", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abc"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"type": "d", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abcd"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 4], "focus": [1, 4]}},
  ]},
  {name: "select-block-type", steps: [
    {"type": "one", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 3], "focus": [1, 3]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
    {"type": "two", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 3], "focus": [2, 3]}},
    {"press": "ControlOrMeta+a", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "two"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 3]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "one"}, {"tag": "p", "text": "x"}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 1], "focus": [2, 1]}},
  ]},
  {name: "slash-mid-text", steps: [
    {"type": "abc /tog", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abc /tog"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 8], "focus": [1, 8]}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": "abc /tog"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "add-block-divider", steps: [
    {"click": "[aria-label=\"Add block\"]", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"type": "line div", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "div", "text": ""}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [2, 0], "focus": [2, 0]}},
  ]},
  {name: "add-block-heading", steps: [
    {"click": "[aria-label=\"Add block\"]", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"type": "Heading 2", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "p", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": null, "focus": null}},
    {"press": "Enter", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h3", "text": ""}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 0], "focus": [1, 0]}},
    {"type": "x", "blocks": [{"tag": "h1", "text": "T"}, {"tag": "h3", "text": "x"}, {"tag": "p", "text": ""}], "selection": {"anchor": [1, 1], "focus": [1, 1]}},
  ]},
];
