(ns editor.selection.range
  "Positions of a doc as DOM points and ranges: a position is [block-id
  offset], counting the characters of the block's text."
  (:require [clojure.string :as str]))

(defn block-element
  "The element of block `block-id` in the doc page on screen."
  [block-id]
  (js/document.querySelector (str "[data-wc=page-viewport] [data-block-id=\"" block-id "\"]")))

(defn dom-point
  "[node offset] of `offset` characters into block `block-id`: the end of its text
  when it is shorter; [element 0] for a block without text; nil when the block is
  not on screen."
  [block-id offset]
  (when-let [block (block-element block-id)]
    (let [walker (js/document.createTreeWalker block js/NodeFilter.SHOW_TEXT)]
      (loop [remaining offset last-node nil]
        (if-let [^js node (.nextNode walker)]
          (let [len (.-length (.-data node))]
            (if (<= remaining len)
              [node remaining]
              (recur (- remaining len) node)))
          (if last-node [last-node (.-length (.-data ^js last-node))] [block 0]))))))

(defn dom-range
  "The DOM range from position [block-id from] to [block-id to] of one block, or nil."
  [block-id from to]
  (when-let [[snode soff] (dom-point block-id from)]
    (when-let [[enode eoff] (dom-point block-id to)]
      (doto (js/document.createRange) (.setStart snode soff) (.setEnd enode eoff)))))

(defn occurrences
  "The [start end] of each place of `needle` (lower case) in `text`, ignoring case."
  [text needle]
  (let [hay (str/lower-case text) n (count needle)]
    (when (pos? n)
      (loop [from 0 out []]
        (let [i (.indexOf hay needle from)]
          (if (neg? i) out (recur (+ i n) (conj out [i (+ i n)]))))))))
