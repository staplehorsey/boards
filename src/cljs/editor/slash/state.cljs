(ns editor.slash.state
  "The block menu a doc offers when \"/\" is typed in an empty block: the
  block types to turn it into, narrowed by what is typed after the slash.
  Original: the insert-block (slash menu) plugin of the page editor. Its
  items are in groups: the block types, the lists, the blocks to put in
  (code, callout, quote, toggle list), files (image, video, file), dividers
  and links. Choosing a file item opens the file picker and the files come
  into the doc as its image and attachment blocks; the link item opens the
  link menu.
  The Workspace link item types an @ (the mention menu opens), the Emoji item
  opens the emoji menu.
  Board, Doc and Folder make an item under the doc (a :file or :folder whose
  :data :block is {:tag :nest ...}, a folder named at random), take the slash
  paragraph's place, and open it; the doc shows it as a nest block
  (editor.nest.views).
  Template opens the templates for docs (board.template.views).
  Table makes a 2x2 table: a :tb-head item under the doc whose :data :block is
  {:tag :table ...}, and a :tb-row item for each row (page.table.model).
  Embed makes the block an embed block (editor.embed.*)."
  (:require [board.text.layout :as layout]
            [clojure.string :as str]
            [editor.callout.state :as callout]
            [editor.core.views.input :as input]
            [file.model :as file]
            [file.state.create :as create]
            [folder.state :as folder]
            [items.new.state.actions :as actions]
            [uni.core.str-index :as str-index]
            [editor.plugin.behavior :as behavior]
            [editor.link.plugin.insert-link.state]
            [editor.plugin.hooks :as hooks]
            [editor.selection.dom :as selection-dom]
            [editor.ref.plugins.search-menu.state :as search]
            [items.state :as items]
            [page.state :as page]
            [page.table.model :as table-model]
            [page.table.state :as table-state]
            [uni.flow :as flow]))

(def plugin {:id :editor.slash.state/plugin})

(def kinds
  "The block types of the menu: id, title, icon, shortcut."
  [[:p "Paragraph" :text-paragraph-20 ["Ctrl" "\\"]]
   [:h1 "Heading 1" :text-h1-20 ["#"]]
   [:h2 "Heading 2" :text-h2-20 ["##"]]
   [:h3 "Heading 3" :text-h3-20 ["###"]]
   [:ul "Bulleted list" :text-list-unordered-20 ["*"]]
   [:ol "Numbered list" :text-list-ordered-20 ["1."]]
   [:checklist "Checklist" :text-checklist-20 ["_"]]
   [:code-block "Code" :text-code-20 ["```"]]
   [:callout "Callout" :text-callout-20 nil]
   [:quote "Quote" :text-blockquote-20 ["Ctrl" ">"]]
   [:togglelist "Toggle list" :text-list-toggle-20 nil]
   [:section-divider "Section divider" :divider-dashed-20 ["***"]]
   [:line-divider "Line divider" :divider-solid-20 ["---"]]])

(def actions
  "The menu's items that are not blocks: [id title icon shortcut]. Image, Video
  and File pick files; External link opens the link menu."
  [[:image "Image" :image-outline-20 nil]
   [:video "Video" :obj-video-20 nil]
   [:file "File" :paperclip-20 nil]
   [:template "Template" :template-20 nil]
   [:workspace-link "Workspace link" :arrow-right-20 ["@"]]
   [:table "Table" :obj-table-20 nil]
   [:board "Board" :file-outline-board-20 nil]
   [:embed "Embed" :embed-outline-20 nil]
   [:doc "Doc" :file-doc-outline-2-20 nil]
   [:folder "Folder" :folder-outline-20 nil]
   [:external-link "External link" :link-20 ["Ctrl" "Shift" "U"]]
   [:emoji "Emoji" :smiley-20 [":"]]])

(def groups
  "The items of the menu by group, in the order of the menu (a rule between
  groups)."
  [[:p :h1 :h2 :h3]
   [:ul :ol :checklist]
   [:code-block :callout :quote :table :togglelist]
   [:board :doc :folder :embed :image :video :file :template]
   [:section-divider :line-divider]
   [:workspace-link :external-link :emoji]])

(def menu-items
  "[id title icon shortcut group] of every item of the menu, in order."
  (let [by-id (into {} (map (juxt first identity)) (concat kinds actions))]
    (vec (mapcat (fn [i ids] (map #(conj (by-id %) i) ids)) (range) groups))))

(def menu
  "What the menu is made of: the :block-kinds that turn the block into a block
  type (they are also the block types of the board's bar menus)."
  {:block-kinds [:p :h1 :h2 :h3 :ul :ol :checklist :code-block]})

(defn- page? [db editor-id]
  (= :page (get-in (items/get-item db editor-id) [:data :file-type])))

(defn- val-of [blocks i] (some-> (get blocks i) val))

(defn- selection-block
  "The block the DOM's selection of editor `editor-id` is in."
  [editor-id]
  (let [{:keys [object-id focus]} @selection-dom/current]
    (when (and (= object-id editor-id) (vector? focus)) (first focus))))

(defn- caret-block [db]
  (let [c (input/caret db)] (when (vector? c) (first c))))

(defn matches
  "The kinds whose title has `query`."
  [query]
  (let [q (str/lower-case (or query ""))]
    (filterv (fn [[_ title]] (str/includes? (str/lower-case title) q)) menu-items)))

(flow/reg-sub ::open (fn [db] (::open db)))

(defn query-of
  "What is typed after the slash in the menu's block."
  [db {:keys [editor-id block-id]}]
  (let [o (page/editable db editor-id)
        text (some-> (get-in o [:data :content block-id]) layout/block-text)]
    (when (and text (str/starts-with? text "/")) (subs text 1))))

(defmethod hooks/on-content-changed-hook :editor.slash.state/plugin
  ;; The menu opens on a slash typed in an empty block, and goes when the
  ;; block no longer starts with one.
  [db _plugin editor-id & _]
  (if-not (page? db editor-id)
    db
    (let [open (::open db)
          o (page/editable db editor-id)
          text-of (fn [id] (some-> (get-in o [:data :content id]) layout/block-text))
          ;; The caret the last edit left is one keystroke behind: the first key
          ;; typed after the doc was opened again, or the caret was moved, is typed
          ;; where the DOM's selection was.
          bid (or (some #(when (= "/" (text-of %)) %) [(caret-block db) (selection-block editor-id)])
                  (caret-block db))
          text (text-of bid)]
      (cond
        (and open (= bid (:block-id open)) (some? (query-of db open)))
        (update-in db [::open :selected] #(min (or % 0) (max 0 (dec (count (matches (query-of db open)))))))
        (and (= "/" text) (= :p (get-in o [:data :content bid :tag])))
        (assoc db ::open {:editor-id editor-id :block-id bid :selected 0})
        open (dissoc db ::open)
        :else db))))

(defn close [db] (dissoc db ::open))

(flow/reg-event ::close close)

(defn move [db delta]
  (if-let [open (::open db)]
    (let [n (count (matches (query-of db open)))]
      (if (pos? n) (assoc-in db [::open :selected] (mod (+ (:selected open) delta) n)) db))
    db))

(flow/reg-event ::move move)

(def ^:private file-accepts
  "What the file picker of each file item offers."
  {:image "image/*" :video "video/*" :file ""})

(defn pick-files!
  "Opens the file picker; the files picked come into the doc `editor-id` at
  `block-id` (an empty paragraph)."
  [vk editor-id block-id kind]
  (let [^js input (js/document.createElement "input")]
    (set! (.-type input) "file")
    (set! (.-multiple input) true)
    (when (seq (file-accepts kind)) (set! (.-accept input) (file-accepts kind)))
    (.addEventListener input "change"
                       (fn [_]
                         (when (pos? (.. input -files -length))
                           (flow/dispatch (keyword "editor.core.state.clipboard" "paste-attachments") vk editor-id
                                          [block-id 0] [block-id 0] (vec (array-seq (.-files input)))))))
    (.click input)))

(defn- make-nest
  "Takes the menu's block out of the doc and makes a board, doc or folder
  (`kind`) in its place, as an item under the doc whose :block says where it
  sits, and opens it. Original: the Board, Doc and Folder items of the slash
  menu (a :file or :folder whose :data :block is {:tag :nest :mode ...})."
  [db vk editor-id block-id kind]
  (let [o (input/object db vk editor-id)
        blocks (input/sorted-blocks o)
        i (input/block-index blocks block-id)
        idx (str-index/key-between (:idx (val-of blocks i)) (:idx (val-of blocks (inc i))))
        block (cond-> {:tag :nest :mode (if (= :board kind) :embed :nest) :idx idx :parent-id editor-id}
                (= :board kind) (assoc :aspect-ratio (/ 4 3)))
        parent (items/get-item db editor-id)
        o' (update-in o [:data :content] dissoc block-id)
        db (-> (input/before-edit db o nil [[block-id 1] [block-id 1]])
               (input/save-object vk o')
               (dissoc ::open))]
    (case kind
      :board (create/create-file db (file/new-file parent :board {:block block}) {} {})
      :doc (create/create-file db (file/new-file parent :page {:block block}) {} {})
      :folder (folder/upsert-new-folder db (actions/new-folder-item parent {:block block}) {:rename-in-titlebar? true}))))

(defn- make-table
  "Takes the menu's block out of the doc and puts a 2x2 table in its place: the
  items of the table under the doc, whose head's :block says where it sits.
  Original: the Table item of the slash menu (insert-table)."
  [db vk editor-id block-id]
  (let [o (input/object db vk editor-id)
        blocks (input/sorted-blocks o)
        i (input/block-index blocks block-id)
        idx (str-index/key-between (:idx (val-of blocks i)) (:idx (val-of blocks (inc i))))
        parent (items/get-item db editor-id)
        o' (update-in o [:data :content] dissoc block-id)
        db (-> (input/before-edit db o nil [[block-id 1] [block-id 1]])
               (input/save-object vk o')
               (dissoc ::open))]
    ;; The table is an edit of its own, which the next edit is not part of.
    (let [table (table-model/new-table parent idx 2 2)
          head-id (:item-id (first table))
          db (-> (reduce items/upsert-item-and-sync db table)
                 (input/reg-checkpoint editor-id))]
      ;; The first cell takes the typing.
      (table-state/focus-cell db head-id (table-state/first-cell db head-id) true))))

(defn apply-kind
  "Turns block `block-id` of doc `editor-id` into the kind `kind` of the menu:
  its text gone, or kept (`keep-text?`, for the kinds that are text blocks); a
  file item opens the file picker, the link item the link menu."
  [db vk editor-id block-id kind keep-text?]
  (let [o (input/object db vk editor-id)]
    (cond
      (and kind o (= :template kind))
      (let [o (assoc-in o [:data :content block-id :content] [])
            db (input/before-edit db o nil [[block-id 1] [block-id 1]])]
        ;; The templates for docs open over the doc.
        (-> (input/save-object db vk o)
            (dissoc ::open)
            (assoc ::input/caret [block-id 0])
            (flow/call-event (keyword "board.template.state" "open-doc-template-dialog"))))

      (and kind o (#{:board :doc :folder} kind))
      (make-nest db vk editor-id block-id kind)

      (and kind o (= :table kind))
      (make-table db vk editor-id block-id)

      (and kind o (#{:image :video :file :external-link :workspace-link :emoji} kind))
      (let [o (assoc-in o [:data :content block-id :content] [])
            db (input/before-edit db o nil [[block-id 1] [block-id 1]])
            db (-> (input/save-object db vk o) (dissoc ::open) (assoc ::input/caret [block-id 0]))
            at [block-id 0]]
        (when (#{:image :video :file} kind) (js/setTimeout #(pick-files! vk editor-id block-id kind) 0))
        (case kind
          :external-link (flow/call-event db :editor.link.plugin.insert-link.state/open editor-id at at)
          :workspace-link (search/type-trigger db vk editor-id "@" at at)
          :emoji (-> (input/insert-replacement-text! db vk editor-id at at ":")
                     (search/open vk editor-id block-id 0 ":" :emoji))
          db))

      :else
    (if (and kind o)
      (let [db (input/before-edit db o nil [[block-id 1] [block-id 1]])
            block (get-in o [:data :content block-id])
            block (-> block
                      (cond-> (not keep-text?) (assoc :content []))
                      (dissoc :checked? :quote-level :callout-level :deco)
                      (merge (case kind
                               :callout {:tag :p :callout-level 1 :indent 0 :callout-icon callout/default-icon :callout-color callout/default-color}
                               :quote {:tag :p :quote-level 1}
                               :code-block {:tag :code-block :indent 0 :syntax :auto}
                               (:h1 :h2 :h3) {:tag kind :indent 0}
                               :checklist {:tag :checklist :checked? false}
                               :section-divider {:tag :divider}
                               :line-divider {:tag :divider :deco :line}
                               {:tag kind})))
            o (assoc-in o [:data :content block-id] block)
            divider? (= :divider (:tag block))
            new-id (random-uuid)
            ;; A divider has no text: the caret goes to a new paragraph after it.
            o (if divider?
                (-> (input/split-at o [block-id 0] new-id)
                    (assoc-in [:data :content new-id] (-> (get-in (input/split-at o [block-id 0] new-id) [:data :content new-id])
                                                          (assoc :tag :p) (dissoc :deco))))
                o)]
        (-> (input/save-object db vk o)
            (dissoc ::open)
            (assoc ::input/caret [(if divider? new-id block-id) 0])))
      (dissoc db ::open)))))

(defn choose
  "Turns the slash menu's block into the kind `kind-id` (the selected one when
  nil), its slash text gone."
  [db vk kind-id]
  (if-let [{:keys [editor-id block-id selected] :as open} (::open db)]
    (apply-kind db vk editor-id block-id
                (or kind-id (first (nth (matches (query-of db open)) selected nil)))
                false)
    db))

(flow/reg-event ::choose choose)

(defn- on-key [f]
  (fn [_plugin {:keys [vk caret-after!]} ^js e]
    (when (::open @flow/app-db)
      (.preventDefault e)
      (f vk caret-after!)
      true)))

(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "arrowdown"] [p ctx e]
  ((on-key (fn [_ _] (flow/dispatch ::move 1))) p ctx e))
(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "arrowup"] [p ctx e]
  ((on-key (fn [_ _] (flow/dispatch ::move -1))) p ctx e))
(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "escape"] [p ctx e]
  ((on-key (fn [_ _] (flow/dispatch ::close))) p ctx e))
(defmethod behavior/on-key-down-shared [:editor.slash.state/plugin "enter"] [p ctx e]
  ((on-key (fn [vk caret-after!]
             (flow/dispatch-sync ::choose vk nil)
             (caret-after!)))
   p ctx e))
