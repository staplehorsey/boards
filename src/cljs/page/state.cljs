(ns page.state
  "A doc page's content. The doc is stored as the original stores it (see
  page.model): its file item has the title, and each other block is a :block
  item under it with its text as nodes. The editor works on the doc as one
  content map (:data :content: the first block is the title, whose id is the
  doc's), made from those items by `editable` and written back into them by
  `save`. An empty paragraph always ends the page. Original: the page
  editor's document (main.js n3) and its title plugin."
  (:require [account.state.user]
            [app.transit :as transit]
            [board.text.layout :as layout]
            [items.state :as items]
            [items.state.ops :as ops]
            [page.model :as model]
            [page.table.model :as table-model]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(defn- sorted [content] (sort-by (comp str :idx val) content))

(defn- title-block-text [content]
  (some-> (first (sorted content)) val layout/block-text))

(defn title-text
  "The text of the first block: the doc's title."
  [content]
  (model/normalize-title (title-block-text content)))

(defn page? [item] (model/page-file? item))

;; ---------------------------------------------------------------------------
;; Reading

(defonce ^{:private true :doc "Block item -> the editor's block made of it, so a block that didn't change is
  the same value (and the editor can tell)."}
  made (js/WeakMap.))

(defn- block-of [item]
  (or (.get made item)
      (let [block (model/data->block (:data item))]
        (.set made item block)
        block)))

(defn- title-content
  "The title as typed (its nodes) while the file's :title is what they make, else
  the :title (a doc renamed from outside the editor)."
  [file]
  (let [title (get-in file [:data :title])
        typed (model/title-text (get-in file [:data :nodes]))
        text (cond (and (seq typed) (or (not (string? title)) (= title (model/normalize-title typed)))) typed
                   (string? title) title
                   :else "")]
    (if (seq text) [text] [])))

(defn live-blocks
  "The block items among `children` (a map of items) that are not deleted."
  [children]
  (filter #(and (= :block (:item-type %)) (not (:deleted %))) (vals children)))

(defn nest-item?
  "Whether `item` is a board, doc or folder that sits in the doc as a block: its
  :data :block says where. Original: the :nest blocks of a page."
  [item]
  (and (#{:file :folder :multipage} (:item-type item)) (map? (get-in item [:data :block]))))

(defn live-nests [children]
  (filter #(and (nest-item? %) (not (:deleted %)) (not (items/removed? %))) (vals children)))

(defn- nest-of
  "The editor's block of the item that sits in the doc."
  [item]
  (-> (get-in item [:data :block]) (dissoc :parent-id) (assoc :item-id (:item-id item) :content [])))

(defn- table-of
  "The editor's block of the table whose head item is `item`."
  [item]
  (-> (get-in item [:data :block]) (dissoc :parent-id) (assoc :item-id (:item-id item) :content [])))

(defn content-of
  "The content map of doc `file` with `children` (a map of its items)."
  [file children]
  (-> {(:item-id file) {:tag :title :content (title-content file)}}
      (into (map (juxt :item-id block-of)) (live-blocks children))
      (into (map (juxt :item-id nest-of)) (live-nests children))
      (into (map (juxt :item-id table-of)) (table-model/heads children))))

(defn hydrate
  "Doc `file` with its blocks as :content, as the editor takes it."
  [file children]
  (assoc-in file [:data :content] (content-of file children)))

(defn editable
  "The doc `id` as the editor takes it: its file with its blocks as :content."
  [db id]
  (when-let [file (items/get-item db id)]
    (when (page? file) (hydrate file (items/children db id)))))

(flow/reg-sub ::doc
              ;; The doc `page-id` with its blocks as :content.
              (fn [{:keys [file children]} _]
                (when (and file (page? file)) (hydrate file children)))
              (fn [page-id] {:file [:items.state/item page-id]
                             :children [:items.state/parent-children page-id]}))

;; ---------------------------------------------------------------------------
;; Writing

(defn with-title-and-tail
  "Page file `item` with its first block a title, an empty paragraph at the
  end, and its :title the title block's text."
  [item]
  (let [content (get-in item [:data :content])
        blocks (vec (sorted content))
        [first-id first-block] (first blocks)
        content (cond-> content
                  (and first-block (not= :title (:tag first-block))) (assoc-in [first-id :tag] :title))
        [last-id last-block] (peek blocks)
        ;; (The doc ends with a plain empty paragraph: after the title alone too.)
        tail? (fn [[id block]]
                (and (not= id first-id) (= :p (:tag block :p)) (empty? (layout/block-text block))
                     (zero? (:indent block 0)) (zero? (:quote-level block 0)) (zero? (:callout-level block 0))))
        content (if (and last-block (not (tail? [last-id last-block])))
                  (assoc content (random-uuid) {:tag :p :idx (str-index/key-between (:idx last-block) nil) :content []})
                  content)]
    (-> item
        (assoc-in [:data :content] content)
        (assoc-in [:data :title] (or (title-text content) "")))))

(defn- save-block
  "The block item of `block` (an editor block) of doc `file`, saved over
  `old` (its item, if it has one) when it changed."
  [db file id block old]
  (if (and old (not (:deleted old)) (identical? block (.get made old)))
    db
    (let [data (model/block->data (get-in old [:data :nodes]) block)]
      (if (and old (not (:deleted old)) (= data (:data old)))
        db
        (items/upsert-item-and-sync db (if old
                                         (assoc old :data data :deleted nil)
                                         (model/block-item file id data)))))))

(defn- save-nest
  "The item that sits in doc `file` as nest block `block`, saved when the
  block's place or mode changed (or it was deleted and is back)."
  [db file-id id block]
  (if-let [item (items/get-item db id)]
    (let [data (-> block (dissoc :content :item-id) (assoc :parent-id file-id))]
      (if (and (= data (get-in item [:data :block])) (not (:deleted item)) (not (items/removed? item)))
        db
        ;; (A block that is back takes its item out of the Trash again.)
        (items/upsert-item-and-sync db (-> item (assoc-in [:data :block] data) (assoc :deleted nil) (ops/with-removed false nil)))))
    db))

(defn- save-table
  "The head of the table that sits in doc `file-id` as block `block`, saved when
  the block's place changed."
  [db file-id id block]
  (if-let [head (items/get-item db id)]
    (let [data (-> block (dissoc :content :item-id) (assoc :parent-id file-id))]
      (if (and (= data (get-in head [:data :block])) (not (:deleted head)))
        db
        (let [back? (some? (:deleted head))
              db (items/upsert-item-and-sync db (-> head (assoc-in [:data :block] data) (assoc :deleted nil)))]
          ;; A table that is back has its rows back.
          (if back?
            (reduce #(items/upsert-item-and-sync %1 (assoc %2 :deleted nil))
                    db (filter #(and (table-model/row? %) (= id (get-in % [:data :head-id])))
                               (vals (items/children db file-id))))
            db))))
    db))

(defn save
  "Saves the edited page item (changes by the editor): its file, and the blocks
  that changed, marked for sync. A block the editor no longer has is deleted."
  [db item]
  (let [item (with-title-and-tail item)
        content (get-in item [:data :content])
        file-id (:item-id item)
        [title-id title-block] (first (sorted content))
        text (title-text content)
        file (-> item
                 (update :data dissoc :content)
                 (update :data model/title-data text (title-block-text content)))
        children (items/children db file-id)
        body (remove (fn [[id _]] (= id title-id)) content)
        db (reduce (fn [db [id block]]
                     (case (:tag block)
                       :nest (save-nest db file-id id block)
                       :table (save-table db file-id id block)
                       (save-block db file id block (get children id))))
                   db body)
        gone (remove #(or (:deleted %) (items/removed? %) (contains? content (:item-id %)))
                     (filter #(or (= :block (:item-type %)) (nest-item? %) (table-model/head? %)) (vals children)))
        ;; A table takes its rows away with it.
        gone-heads (into #{} (comp (filter table-model/head?) (map :item-id)) gone)
        gone-rows (filter #(and (table-model/row? %) (not (:deleted %)) (gone-heads (get-in % [:data :head-id])))
                          (vals children))
        user-id (flow/sub db :account.state.user/user-id)
        ;; A block takes its item away with it: a board, doc or folder goes to the
        ;; Trash (where it can be restored), as in the original.
        db (reduce (fn [db b]
                     (items/upsert-item-and-sync
                      db (if (nest-item? b) (ops/with-removed b true user-id) (assoc b :deleted (transit/now)))))
                   db (concat gone gone-rows))]
    (if (= file (items/get-item db file-id))
      db
      (items/upsert-item-and-sync db file))))
