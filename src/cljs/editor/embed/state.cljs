(ns editor.embed.state
  "A doc's embed block: {:tag :embed :idx …} with, once it has been filled in,
  an :item-id (a board, doc or folder of the workspace, shown as the nest frame
  shows one) or a :url (a player of a known provider in a frame, or a link card).
  A new embed asks for what to embed: an address, an embed code, or the name
  of an item to search the workspace for. Original: editor.embed.state
  (insert-embed) and editor.embed.input-mode.state."
  (:require [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [editor.embed.model :as model]
            [items.model :as items-model]
            [items.state :as items]
            [task.state.index :as task-index]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def ^:private page-vk {:page? true})

(def ^:private embeddable #{:file :folder :multipage})

(defn results
  "The items of the workspace whose name has `query`, to embed (at most 8)."
  [db query current-id]
  (let [q (str/lower-case (str/trim (or query "")))]
    (when (seq q)
      (->> (items/all-items db)
           (filter #(and (embeddable (:item-type %)) (not (:deleted %)) (not= current-id (:item-id %))
                         (not (get-in % [:data :block]))
                         (some-> (items-model/item-label %) str/lower-case (str/includes? q))))
           (sort-by #(or (items-model/item-label %) ""))
           (take 8)
           vec))))

(defn set-embed
  "Block `block-id` of doc `editor-id` embeds what `attrs` say (:item-id or :url)."
  [db editor-id block-id attrs]
  (if-let [o (input/object db page-vk editor-id)]
    (-> (input/before-edit db o nil [[block-id 0] [block-id 0]])
        (input/save-object page-vk (update-in o [:data :content block-id] #(-> % (dissoc :item-id :url) (merge attrs)))))
    db))

(flow/reg-event ::set-embed set-embed)

(defn embed-text
  "Fills block `block-id` with what `text` is: an address or embed code, which
  becomes the embed's :url."
  [db editor-id block-id text]
  (if-let [url (model/address text)]
    (set-embed db editor-id block-id {:url url})
    db))

(flow/reg-event ::embed-text embed-text)

(defn remove-embed
  "Block `block-id` goes back to an empty paragraph."
  [db editor-id block-id]
  (if-let [o (input/object db page-vk editor-id)]
    (let [block (get-in o [:data :content block-id])]
      (-> (input/before-edit db o nil [[block-id 0] [block-id 0]])
          (input/save-object page-vk (assoc-in o [:data :content block-id] {:tag :p :idx (:idx block) :content []}))
          (assoc ::input/caret [block-id 0])))
    db))

(flow/reg-event ::remove-embed remove-embed)

(defn paste-task-link
  "A pasted link to a task, at the caret of a doc, embeds the task: the block
  becomes the embed when it is empty, else a block of it comes after. nil when
  `url` is not a link to a task, or the editor is not a doc's. Original: the
  task editor plugin and the embedded task view (main.js:322590, 473744)."
  [db vk object-id anchor focus url]
  (when (and (vector? anchor) (= anchor focus))
    (when-let [task (task-index/task-from-url db url)]
      (when-let [o (input/object db vk object-id)]
        (when (= :page (get-in o [:data :object-type]))
          (let [block-id (first anchor)
                block (get-in o [:data :content block-id])
                what {:item-id (:item-id task)}
                blank? (every? (comp empty? :text) (nodes/leaves (input/block-content o block-id)))
                o' (if blank?
                     (assoc-in o [:data :content block-id] (assoc what :tag :embed :idx (:idx block) :content []))
                     (let [blocks (input/sorted-blocks o)
                           i (input/block-index blocks block-id)
                           idx (str-index/key-between (:idx block) (some-> (get blocks (inc i)) val :idx))]
                       (assoc-in o [:data :content (random-uuid)] (assoc what :tag :embed :idx idx :content []))))]
            (-> (input/save-object (input/before-edit db o nil) vk o')
                (assoc ::input/caret [block-id 0]))))))))
