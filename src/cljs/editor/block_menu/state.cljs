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

(defn open-slash
  "Opens the menu over the empty paragraph `block-id` of doc `editor-id`
  where \"/\" was typed: the slash isn't typed, the menu's search line takes
  the keyboard. Original: the insert-block (slash) plugin, which opens the
  block menu."
  [db editor-id block-id]
  (-> db
      (assoc ::open {:editor-id editor-id :block-id block-id :slash? true})
      (assoc ::input/caret [block-id 0])))

(flow/reg-event ::open-slash open-slash)

(defn open-insert
  "Opens the menu of the empty paragraph `block-id` of doc `editor-id` from its Add
  block button: what is chosen is made of the paragraph itself, as from a slash.
  Original: the Add block button (fWf), which opens the insert-block menu."
  [db editor-id block-id]
  (-> db
      (assoc ::open {:editor-id editor-id :block-id block-id :insert? true})
      (assoc ::input/caret [block-id 0])))

(flow/reg-event ::open-insert open-insert)

(defn cancel
  "Closes the menu (Escape). One opened by a slash leaves the slash typed in its
  block, the caret after it; otherwise the caret goes back where it was."
  [db vk]
  (let [{:keys [editor-id block-id slash?]} (::open db)
        db (close db)]
    (if slash?
      (input/insert-replacement-text! db vk editor-id [block-id 0] [block-id 0] "/")
      db)))

(flow/reg-event ::cancel cancel)

(defn erase
  "Backspace in the empty search line of a menu opened by a slash closes it,
  the caret back in its block (the slash is erased)."
  [db]
  (let [{:keys [block-id]} (::open db)]
    (-> (close db) (assoc ::input/caret [block-id 0]))))

(flow/reg-event ::erase erase)

(defn choose
  "Applies the kind `kind` of the menu to its block, and closes the menu. A
  menu opened by a slash makes its (empty) block the kind chosen, whatever it is."
  [db vk kind]
  (if-let [{:keys [editor-id block-id slash? insert?]} (::open db)]
    (let [db (close db)]
      (cond
        (nil? kind) db
        (or slash? insert?) (slash/apply-kind db vk editor-id block-id kind false)
        (text-kinds kind) (slash/apply-kind db vk editor-id block-id kind true)
        :else (let [[db new-id] (paragraph-after db vk editor-id block-id)]
                (slash/apply-kind db vk editor-id new-id kind false))))
    db))

(flow/reg-event ::choose choose)
