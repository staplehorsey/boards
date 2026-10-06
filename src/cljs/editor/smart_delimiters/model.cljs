(ns editor.smart-delimiters.model
  "Smart quotes and delimiters: a typed ' or \" becomes a curly quote that
  opens or closes by the character before it, and a delimiter typed over a
  selection wraps it. Original: editor.smart-delimiters.model (w5c, x5c, s5c
  and the supports-smart-quotes? of marks and blocks).
  The :code mark turns the quotes it is put on straight and the quotes it is
  taken off curly again (on-wrap, on-unwrap: u5c, w5c).
  Quotes are not made curly in a code block either (supports-smart-quotes?
  of the code block type is false)."
  (:require [editor.core.model.nodes :as nodes]))

(def ^:private opening-contexts
  "After these a quote opens. Original: v5c."
  #{"‹" "/" "(" "<" "{" "«" "["})

(def ^:private whitespace-re
  ;; Built from a string: the line separators among these can't be in a regex literal.
  (js/RegExp. "^[\\u0020\\u00A0\\u1680\\u2000-\\u200A\\u202F\\u205F\\u3000\\u2028\\u2029\\u200B]+$"))

(defn supports-smart-quotes?
  "Whether quotes typed after text marked `marks` in a block of `tag` are
  made curly: code and code blocks aren't. Original: supports-smart-quotes?
  (false for :code and for the code block)."
  ([marks] (supports-smart-quotes? marks nil))
  ([marks tag]
   (and (not= :code-block tag)
        (not-any? #(= :code (nodes/mark-key %)) marks))))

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

(defn- requote
  "`content` with each character from `from` to `to` (nil: the end) that
  `f` (given the character before it, nil at the start, and the character)
  answers a replacement for replaced, one after the other."
  [content from to f]
  (let [leaves (nodes/leaves content)
        s (nodes/text content)]
    (if-not (= (count s) (transduce (map #(count (:text %))) + leaves))
      content
      (let [cs (reduce (fn [cs i]
                         (if-let [r (f (when (pos? i) (nth cs (dec i))) (nth cs i))]
                           (assoc cs i r)
                           cs))
                       (vec s) (range from (min (or to (count s)) (count s))))
            new-s (apply str cs)]
        (if (= new-s s)
          content
          (nodes/build (second (reduce (fn [[off out] leaf]
                                         (let [n (count (:text leaf))]
                                           [(+ off n) (conj out (assoc leaf :text (subs new-s off (+ off n))))]))
                                       [0 []] leaves))))))))

(defn straighten
  "The curly quotes from `from` to `to` of `content` made straight, as the
  :code mark goes on. Original: u5c (t5c) on-wrap."
  [content from to]
  (requote content from to (fn [_ c] (case c ("“" "”") "\"" ("‘" "’") "'" nil))))

(defn curl
  "The straight quotes from `from` to `to` of `content` made curly, as the
  :code mark goes off. Original: w5c on-unwrap."
  [content from to]
  (requote content from to (fn [prev c] (when (#{"'" "\""} c) (smart-quote prev c)))))
