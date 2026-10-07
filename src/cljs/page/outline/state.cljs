(ns page.outline.state
  "A doc's outline: its title and headings, which the outline panel lists, and
  the one the reader is at. Original: page.outline.state (outline-blocks zWf,
  highlighted-block DWf, scroll-to-block EWf; main.js:283118-283165)."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [items.state]
            [page.state]
            [uni.flow :as flow]))

(def outline-tags
  "The blocks the outline lists. Original: the set in zWf (:title :h1 :h2 :h3)."
  #{:title :h1 :h2 :h3})

(defn outline-blocks
  "The title and headings of `content` that have text, in document order, as
  [[id block] …]. Original: zWf."
  [content]
  (->> content
       (sort-by (comp str :idx val))
       (filter (fn [[_ b]] (and (outline-tags (:tag b)) (not (str/blank? (layout/block-text b))))))
       vec))

(flow/reg-sub ::outline-blocks
              (fn [item _] (outline-blocks (get-in item [:data :content])))
              (fn [item-id] [:page.state/doc item-id]))

(defn highlighted-block-id
  "The heading the reader is at: the first whose bottom edge is below the top
  of the viewport (`view-top`), else the last; `tops` gives [id bottom]
  of each heading in order, in the same coordinates. A heading that was
  clicked stays the one while it is in view. Original: DWf."
  [tops view-top view-bottom clicked-id]
  (let [by-id (into {} tops)]
    (if (and clicked-id (when-let [bottom (by-id clicked-id)] (and (>= bottom view-top) (<= bottom view-bottom))))
      clicked-id
      (or (some (fn [[id bottom]] (when (>= bottom view-top) id)) tops)
          (first (peek (vec tops)))))))
