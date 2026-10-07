(ns editor.a11y.model
  "What a screen reader is told about the block the caret is in. Original:
  editor.a11y.plugin.views (block->screen-reader)."
  (:require [clojure.string :as str]
            [editor.core.model.nodes :as nodes]))

(defn- text [block] (nodes/text (:content block [])))

(defn ordinal
  "The number of the numbered list block `i` of `blocks` (in document order) among the ones
  right before it of its level."
  [blocks i]
  (let [level (:indent (nth blocks i) 0)]
    (loop [j (dec i) n 1]
      (let [b (when-not (neg? j) (nth blocks j nil))]
        (cond
          (nil? b) n
          (> (:indent b 0) level) (recur (dec j) n)
          (and (= (:indent b 0) level) (= :ol (:tag b))) (recur (dec j) (inc n))
          :else n)))))

(defn- plural [n one many] (str n " " (if (= 1 n) one many)))

(defn describe
  "The words for block `i` of `blocks`, the doc's blocks in order, as the original
  says them: \"Heading 1, text\", \"Bullet, text\", \"Checked Item, text\"."
  [blocks i]
  (let [b (nth blocks i)
        t (text b)]
    (case (:tag b)
      :checklist (str (if (:checked? b) "Checked " "Unchecked ") "Item, " t)
      :togglelist (str "Item, " t)
      :ul (str (case (mod (:indent b 0) 3) 1 "White Bullet" 2 "Black Square" "Bullet") ", " t)
      :ol (str (ordinal blocks i) ". " t)
      :code-block (str "Code block, " t)
      :quote-block (str "Quote block, " t)
      :callout (str "Callout, " t)
      :divider "Divider"
      :h1 (str "Heading 1, " t)
      :h2 (str "Heading 2, " t)
      :h3 (str "Heading 3, " t)
      :attachment (str "Image, " t)
      :embed (str "Embedded " (name (or (:embed-type b) :link)) " block")
      (if (str/blank? t) "Empty" t))))
