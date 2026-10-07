(ns editor.block-menu.state
  "The menu the handle of a block of a doc opens: the block types of the
  slash menu with a search line, to turn the block into one of them (its text
  stays), or, for the items that put something in the doc (an image, a board, a
  divider …), to add that after it. The menu opens over the block, keeps the
  keyboard (typing narrows it, the arrows and Enter pick, Escape closes) and
  closes when it has done its work (what is typed and the item lit are the
  menu's own, in editor.block-menu.views). Original: editor.block-menu.state of the
  page editor (the \"Change block\" button)."
  (:require [editor.core.views.input :as input]
            [editor.slash.state :as slash]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def ^:private text-kinds
  "The kinds that are the block itself, turned into, the text kept."
  #{:p :h1 :h2 :h3 :ul :ol :checklist :code-block :callout :quote :togglelist})

(defn matches
  "The items of the menu whose title has `query`."
  [query]
  (slash/matches query))

(flow/reg-sub ::open (fn [db] (::open db)))

(defn open
  "Opens the menu of block `block-id` of doc `editor-id`."
  [db editor-id block-id]
  (assoc db ::open {:editor-id editor-id :block-id block-id}))

(flow/reg-event ::open open)

(defn close [db] (dissoc db ::open))

(flow/reg-event ::close close)

(defn- paragraph-after
  "`db` with an empty paragraph after block `block-id` of doc `editor-id`, and
  its id."
  [db vk editor-id block-id]
  (let [o (input/object db vk editor-id)
        blocks (input/sorted-blocks o)
        i (input/block-index blocks block-id)
        idx (str-index/key-between (:idx (val (nth blocks i))) (some-> (get blocks (inc i)) val :idx))
        new-id (random-uuid)
        o' (assoc-in o [:data :content new-id] {:tag :p :idx idx :content []})]
    [(-> (input/before-edit db o nil [[block-id 0] [block-id 0]]) (input/save-object vk o')) new-id]))

(defn choose
  "Applies the kind `kind` of the menu to its block, and closes the menu."
  [db vk kind]
  (if-let [{:keys [editor-id block-id]} (::open db)]
    (let [db (close db)]
      (cond
        (nil? kind) db
        (text-kinds kind) (slash/apply-kind db vk editor-id block-id kind true)
        :else (let [[db new-id] (paragraph-after db vk editor-id block-id)]
                (slash/apply-kind db vk editor-id new-id kind false))))
    db))

(flow/reg-event ::choose choose)
