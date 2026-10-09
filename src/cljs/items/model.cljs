(ns items.model
  "Labels and URL slugs for items."
  (:require [clojure.string :as str]
            [goog.crypt :as crypt]))

(defn persisted
  "`item` as it is saved, synced and exported: without what the editor keeps in it only while it
  edits, the cell a table is editing (:edit-cell) and that cell's blocks (:content), which another
  person or a file would take for the table's."
  [item]
  (if (and (= :fresh-table (get-in item [:data :object-type])) (get-in item [:data :edit-cell]))
    (update item :data dissoc :edit-cell :content)
    item))

(defmulti item-label
  "The name shown for an item, by item type."
  :item-type)
(defmethod item-label :default [_] nil)
(defmethod item-label :trash [_] "Trash")
;; Original: $W.Lfc.
(defmethod item-label :folder [item] (get-in item [:data :name]))
;; The local library has a single section, shown as My boards.
(defmethod item-label :section [_] "My boards")

(defmulti item-type-name
  "A lowercase name for the item's kind (\"board\", \"folder\"…).
  Original: items.model/item-type-name ($W.bY)."
  :item-type)
(defmethod item-type-name :default [item] (some-> (:item-type item) name))
;; The local library's only section is the private one.
(defmethod item-type-name :section [_] "private")

(defmulti rename-item
  "`item` renamed to `title`, by item type. Original: items.model/rename-item."
  (fn [item _title] (:item-type item)))
(defmethod rename-item :default [item title] (assoc-in item [:data :title] title))
;; Original: Mfc.
(defmethod rename-item :folder [item title] (assoc-in item [:data :name] title))

(def ^:private base58-alphabet "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz")

(defn base58
  "Base58 (Bitcoin alphabet) of a byte array, keeping leading zero bytes as 1s."
  [bytes]
  (when (seq bytes)
    (let [leading-zeros (count (take-while zero? bytes))
          digits (reduce (fn [digits byte]
                           (loop [digits digits i 0 carry byte]
                             (cond
                               (< i (count digits))
                               (let [n (+ (bit-shift-left (nth digits i) 8) carry)]
                                 (recur (assoc digits i (mod n 58)) (inc i) (quot n 58)))
                               (pos? carry) (recur (conj digits (mod carry 58)) (inc i) (quot carry 58))
                               :else digits)))
                         [0] bytes)]
      (apply str (concat (repeat leading-zeros (first base58-alphabet))
                         (map #(nth base58-alphabet %) (rseq digits)))))))

(defn short-id
  "The compact id used in URLs: base58 of the uuid's 16 bytes."
  [id]
  (when id (base58 (vec (crypt/hexToByteArray (str/replace (str id) "-" ""))))))

(def ^:private anchor-prefix
  "The bytes a block anchor starts with (the original's, read off the links it
  makes)."
  [0xe6 0xca 0xf7 0xcd 0xdb 0x61 0xc3 0xd9 0x10])

(defn block-anchor
  "The anchor of block `block-id` in a link to it (after the @): base58 of a
  fixed prefix and the block's uuid. Original: the anchor of the block link
  (KLd's route)."
  [block-id]
  (base58 (into anchor-prefix (crypt/hexToByteArray (str/replace (str block-id) "-" "")))))

(def ^:private alphabet-index (into {} (map-indexed (fn [i c] [c i])) base58-alphabet))

(defn anchor-block-id
  "The uuid of the block `anchor` (of block-anchor) is of, or nil."
  [anchor]
  (when (and (string? anchor) (every? alphabet-index anchor))
    (let [n (reduce (fn [n c] (+ (* n (js/BigInt 58)) (js/BigInt (alphabet-index c)))) (js/BigInt 0) anchor)
          hex (.padStart (.toString n 16) 32 "0")
          hex (subs hex (- (count hex) 32))]
      (when (= (count anchor) 35)
        (uuid (str (subs hex 0 8) "-" (subs hex 8 12) "-" (subs hex 12 16) "-" (subs hex 16 20) "-" (subs hex 20)))))))

(defn short-id->uuid
  "The uuid a short id (of short-id) is of, or nil."
  [short]
  (when (and (string? short) (<= 1 (count short) 24) (every? alphabet-index short))
    (let [n (reduce (fn [n c] (+ (* n (js/BigInt 58)) (js/BigInt (alphabet-index c)))) (js/BigInt 0) short)
          hex (.padStart (.toString n 16) 32 "0")]
      (when (= 32 (count hex))
        (uuid (str (subs hex 0 8) "-" (subs hex 8 12) "-" (subs hex 12 16) "-" (subs hex 16 20) "-" (subs hex 20)))))))

(defn- slug-words [label]
  (when label
    (->> (str/split (-> (str/lower-case label) (.normalize "NFD") (str/replace #"[̀-ͯ]" ""))
                    #"[^a-zA-Z0-9]")
         (remove str/blank?))))

(defn item-slug
  "URL path segment for an item: its label as words, then its short id."
  [item]
  (when item
    (str (when-let [words (seq (slug-words (-> (item-label item) (some-> (str/replace "&" " and ") (str/replace "@" " at ")))))]
           (let [slug (str/join "-" words)]
             (str (subs slug 0 (min 64 (count slug))) "-")))
         (short-id (:item-id item)))))

(defmulti folder-like?
  "Whether an item lists items like a folder. Original: items.model/folder-like?
  ($W.tG). (The original's multipage files are folder-like too.)"
  :item-type)
(defmethod folder-like? :default [_] false)
(defmethod folder-like? :folder [_] true)
