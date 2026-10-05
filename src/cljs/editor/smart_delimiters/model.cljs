(ns editor.smart-delimiters.model
  "Smart quotes and delimiters: a typed ' or \" becomes a curly quote that
  opens or closes by the character before it, and a delimiter typed over a
  selection wraps it. Original: editor.smart-delimiters.model (w5c, x5c, s5c
  and the supports-smart-quotes? of marks and blocks).
  TODO(port): the :code mark turning quotes straight and curly again as it
  is applied and removed (YDm, jGb), and a delimiter typed over a selection
  of the original's other block types (no code blocks here)."
  (:require [editor.core.model.nodes :as nodes]))

(def ^:private opening-contexts
  "After these a quote opens. Original: v5c."
  #{"‹" "/" "(" "<" "{" "«" "["})

(def ^:private whitespace-re
  ;; Built from a string: the line separators among these can't be in a regex literal.
  (js/RegExp. "^[\\u0020\\u00A0\\u1680\\u2000-\\u200A\\u202F\\u205F\\u3000\\u2028\\u2029\\u200B]+$"))

(defn supports-smart-quotes?
  "Whether quotes typed after text marked `marks` are made curly: code
  isn't. Original: supports-smart-quotes? (false for :code)."
  [marks]
  (not-any? #(= :code (nodes/mark-key %)) marks))

(defn smart-quote
  "The curly quote that `quote` (' or \") typed after `prev` (the character
  before it; nil at a block's start) becomes. Original: w5c."
  [prev quote]
  (let [double? (= "\"" quote)
        opening? (or (nil? prev)
                     (contains? opening-contexts prev)
                     (and (= "“" prev) (= "'" quote))
                     (and (= "‘" prev) (= "\"" quote))
                     (boolean (re-find whitespace-re prev)))]
    (if opening? (if double? "“" "‘") (if double? "”" "’"))))

(defn wrapping-pair
  "[open close] for `typed` over a selection, or nil when it doesn't wrap.
  `open-smart?` and `close-smart?`: whether quotes at the selection's start
  and end are made curly. Original: x5c."
  [typed open-smart? close-smart?]
  (case typed
    "'" [(if open-smart? "‘" "'") (if close-smart? "’" "'")]
    "\"" [(if open-smart? "“" "\"") (if close-smart? "”" "\"")]
    ("(" ")") ["(" ")"]
    ("{" "}") ["{" "}"]
    ("[" "]") ["[" "]"]
    ("<" ">") ["<" ">"]
    ("‹" "›") ["‹" "›"]
    ("«" "»") ["«" "»"]
    nil))
