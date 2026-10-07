(ns board.clipboard.apps.build
  "What the converters of other apps' clipboards (Excalidraw, Miro, Lucidchart, Figma) have in
  common: the sizes of text they pick from, text made of lines, a group, and the text of an
  object as the editor of its type reads it. A converter makes the objects of the board it
  pastes into ({:objects [...] :copy-id id}, see board.clipboard.apps)."
  (:require [board.clipboard.data :as data]
            [board.editor.state :as editor]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [editor.core.model.html :as html]
            [geom.rect :as rect]
            [uni.core.str-index :as str-index]))

(def text-px
  "The pixel size of each text size. Original: oxb."
  {:xs 13 :s 15 :m 18 :l0 21 :l1 27 :l2 36 :l3 60 :l4 90 :l5 126 :l6 220 :l7 385 :l8 675})

(defn font-size-key
  "The text size of `object` nearest to `px`, the larger on a tie. Original: ozf."
  [object px]
  (when (and (rect/finite-number? px) (pos? px))
    (->> (map-indexed vector (text-state/supported-text-sizes object))
         (sort-by (fn [[i k]] [(js/Math.abs (- px (text-px k))) (- i)]))
         first second)))

(defn lines-content
  "The content of `text`: a block a line. Original: VAf."
  [text]
  (second (reduce (fn [[prev out] line]
                    (let [k (str-index/key-between prev nil)]
                      [k (assoc out (random-uuid) {:tag :p :idx k :content (if (seq line) [line] [])})]))
                  [nil {}] (str/split text #"\r?\n" -1))))

(def ^:private list-tags #{:ul :ol :checklist})

(defn- indent-lists-after-text
  "The list blocks that follow text, one level further in (as the original's HTML reader
  leaves them for a paste that doesn't start with the list)."
  [blocks]
  (second (reduce (fn [[shift out] block]
                    (let [list? (list-tags (:tag block))
                          prev-text? (and (seq out) (not (list-tags (:tag (peek out)))))
                          shift (cond (not list?) 0 prev-text? 1 :else shift)]
                      [shift (conj out (if (and list? (pos? shift)) (update block :indent (fnil + 0) shift) block))]))
                  [0 []] blocks)))

(defn html-content
  "The content of the HTML `text` for an object of `object-type`, as its editor reads it
  (the tags it supports): nil when it holds no text. When it can't be read, its text
  stripped of tags. Original: MUf with WYb."
  [object-type text]
  (when (and (string? text) (not (str/blank? text)))
    (try
      (some-> (html/parse-blocks text {:block-tags (editor/supported-block-tags object-type)
                                       :inline-tags (editor/supported-inline-tags object-type)})
              indent-lists-after-text
              data/blocks->content)
      (catch :default _
        (data/blocks->content [{:tag :p :leaves [{:text (str/trim (str/replace text #"<[^>]*>" " ")) :marks []}]}])))))

(defn points-rect
  "The rect that encloses the board points `pts`. Original: Vq of rects of no size."
  [pts]
  (rect/bounding-rect (map #(assoc % :width 0 :height 0) pts)))

(defn group-object
  "A group of `rect` (the whole it holds) in board `file-id`."
  [file-id rect]
  {:item-id (random-uuid) :parent-id file-id :item-type :object
   :data {:object-type :group :v 91 :content nil :rect rect}})
