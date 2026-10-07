(ns common.backlinks.state
  "The backlinks of a board or doc: the files that mention it (a mention in the
  text of a doc or of a board's object) or embed it (an embed block of a doc),
  with the text around each. They are found among the items the app holds, when
  the panel is open. Original: common.backlinks.state (refresh-backlinks,
  results, toggle-open), which asks the server's link index."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [items.model :as items-model]
            [items.state :as items]
            [page.model :as page-model]
            [uni.flow :as flow]))

(flow/reg-sub ::open? (fn [db item-id] (boolean (get-in db [::open item-id]))))

(defn toggle-open
  "Shows or hides the backlinks of item `item-id`."
  [db item-id]
  (update-in db [::open item-id] not))

(flow/reg-event ::toggle-open toggle-open)

(defn- mentions?
  "Whether the inline `content` of a text object mentions item `item-id`."
  [content item-id]
  (boolean (some #(and (vector? %) (= :ref (first %)) (map? (second %)) (= item-id (:item-id (second %))))
                 (tree-seq vector? seq content))))

(defn- block-reference
  "The text of block item `block` when it mentions or embeds `item-id`, else nil."
  [block item-id]
  (let [data (:data block)]
    (cond
      (= :embed (:tag data))
      (when (= item-id (:item-id data)) "Embedded")

      (some #(and (map? %) (= :ref (:tag %)) (= item-id (:item-id %))) (vals (:nodes data)))
      (layout/block-text (page-model/data->block data)))))

(defn- object-reference
  "The text of the board object `object` when it mentions `item-id`, else nil."
  [object item-id]
  (let [blocks (sort-by (comp str :idx val) (get-in object [:data :content]))]
    (when (some #(mentions? (:content (val %)) item-id) blocks)
      (str/join " " (map (comp layout/block-text val) blocks)))))

(defn backlinks
  "The files that refer to item `item-id`: [{:item file :excerpts [text …]}], by
  title."
  [db item-id]
  (let [by-source (reduce (fn [out item]
                            (let [text (case (:item-type item)
                                         :block (block-reference item item-id)
                                         :object (object-reference item item-id)
                                         nil)]
                              (cond-> out
                                (and text (not (:deleted item)) (not= item-id (:parent-id item)))
                                (update (:parent-id item) (fnil conj []) text))))
                          {} (items/all-items db))]
    (->> by-source
         (keep (fn [[source-id excerpts]]
                 (let [source (items/get-item db source-id)]
                   (when (and source (not (:deleted source)) (not (items/removed? source)))
                     {:item source :excerpts (vec (distinct excerpts))}))))
         (sort-by #(str/lower-case (or (items-model/item-label (:item %)) "")))
         vec)))

(flow/reg-sub ::backlinks (fn [db item-id] (when (get-in db [::open item-id]) (backlinks db item-id))))
