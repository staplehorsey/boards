(ns multipage.state
  "Tabbed folders (:multipage items): a titled item whose children, boards,
  docs and folders, are its pages, shown one at a time under a row of tabs.
  Opening one opens a page. Original: multipage.state (redirect-tab-id,
  display-item-as-child?), multipage.state.pages (add-tab, add-page),
  multipage.state.tab (selected-tab-id) and the multipage entries of
  items.model, items.state.select and file.model.

  The original keeps the tab shown per pane and per user in the tab root
  (multipage.state.tab/root); here the last page opened is remembered per
  tabbed folder:

      {::selected-tab {multipage-id page-id}}"
  (:require [app.transit :as transit]
            [ai.chat.state]
            [board.template.state]
            [file.model :as file]
            [file.state.create :as create]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.new.state.actions :as actions]
            [items.state :as items]
            [items.state.access]
            [items.state.ops :as ops]
            [items.state.select :as select]
            [items.state.tree :as items.tree]
            [items.url]
            [red.hooks :as hooks]
            [red.router]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]
            [workspace.state.get]))

;; Like a folder, a tabbed folder is named by its :name (the original's Cg).
(defmethod model/item-label :multipage [item] (get-in item [:data :name]))
(defmethod model/rename-item :multipage [item title] (assoc-in item [:data :name] title))
(defmethod model/item-type-name :multipage [_] "file") ; Original: bY
(defmethod model/folder-like? :multipage [_] true)
(defmethod tree/can-parent? :multipage [_] true)
(defmethod tree/orderable-tree-item? :multipage [_] true)

;; A page is a board, a doc or a folder (original: "Add folder page").
(defn- page? [item] (and (#{:file :folder} (:item-type item)) (not (items/removed? item)) (not (items/deleted? item))))

(flow/reg-sub ::page-ids
              ;; The ordered pages of tabbed folder `id`. Original: the tabs of mpX.
              (fn [{:keys [ids children]}] (vec (filter #(page? (get children %)) ids)))
              (fn [id] {:ids [:items.state.tree/ordered-child-ids id] :children [:items.state/parent-children id]}))

(flow/reg-sub ::selected-page-id
              ;; Original: multipage.state.tab/selected-tab-id.
              (fn [{:keys [pages chosen]}] (if (some #{chosen} pages) chosen (first pages)))
              (fn [id] {:pages [::page-ids id] :chosen [::chosen-page-id id]}))

(flow/reg-sub ::chosen-page-id (fn [db id] (get-in db [::selected-tab id])))

(defn remember-page
  "Original: the did-select-multipage hook."
  [db multipage-id page-id]
  (assoc-in db [::selected-tab multipage-id] page-id))

(flow/reg-event ::remember-page remember-page)

(defn- open-page [db page]
  (flow/dispatch-next (remember-page db (:parent-id page) (:item-id page))
                      :red.router/replace (flow/sub db :items.url/labeled-route page)))

(defmethod select/select-item :multipage [db item opts]
  ;; Original: redirect-tab-item. A tabbed folder shows its selected page.
  (if-let [page-id (flow/sub db ::selected-page-id (:item-id item))]
    (open-page db (items/get-item db page-id))
    (select/select db item opts)))

;; ---------------------------------------------------------------------------
;; Adding pages

(def page-types
  "What a new page can be, in the order of the add menus, with the command
  each registers. Original: v5h."
  [{:type :board :title "Board" :icon :file-outline-board-20 :command :add-board-page :command-title "Add board page"}
   {:type :page :title "Doc" :icon :file-doc-outline-2-20 :command :add-doc-page :command-title "Add doc page"}
   {:type :ask-agent :title "Ask agent..." :icon :ask-ai-outline-20 :command :ask-agent-to-add-page
    :command-title "Ask agent to add page"}
   {:type :from-template :title "From template" :icon :template-20 :command :add-page-from-template
    :command-title "Add page from template"}
   {:type :folder :title "Folder" :icon :folder-outline-20 :command :add-folder-page :command-title "Add folder page"}])

(defn add-tab
  "Adds a page of `type` (:board, :page, :folder, :from-template or
  :ask-agent) to tabbed folder `multipage-id`, and opens it. A new board or
  folder starts renaming in its tab. Original: multipage.state.pages/add-tab
  (P5h, M5h)."
  [db multipage-id type]
  (let [parent (items/get-item db multipage-id)
        from :multipage-new-tab]
    (case type
      :board (create/create-file db (file/new-file parent :board {}) {:from from} {})
      :page (create/create-file db (file/new-file parent :page {}) {:from from} {})
      :folder (actions/new-folder db {:parent-id multipage-id :from from})
      :from-template (flow/dispatch-next db :board.template.state/open-template-dialog {:location-id multipage-id})
      :ask-agent (flow/dispatch-next db :ai.chat.state/ask-agent {:parent-id multipage-id :from from})
      (do (js/console.warn "Unknown tabbed container page type" (str type)) db))))

(flow/reg-event ::add-tab add-tab)

(defn add-page
  "Adds a board to the tabbed folder and opens it."
  [db multipage-id]
  (add-tab db multipage-id :board))

(flow/reg-event ::add-page add-page)

(defn- new-multipage-for
  "A tabbed folder in `file`'s place, named after it. Original: R5h's N6d
  with the file's name, icon and order."
  [db file]
  (let [parent (items/get-item db (:parent-id file))
        index (flow/sub db :items.state.tree/children-index (:parent-id file))
        key (some->> (vindex/key-of index (:item-id file)) (vindex/key-before-key index))
        item {:item-id (random-uuid) :parent-id (:parent-id file) :item-type :multipage :created (transit/now)
              :data (cond-> {:name (model/item-label file)}
                      (get-in file [:data :icon-name]) (assoc :icon-name (get-in file [:data :icon-name])))
              :access :readwrite :owned? (:owned? parent)}]
    (if key (tree/with-order item key) item)))

(defn convert-to-multipage
  "Makes board or doc `file-id` the first page of a new tabbed folder in its
  place, then adds a page of `type` there. Original: multipage.state.pages/
  add-page (Q5h, T5h, R5h)."
  [db file-id type]
  (let [file (items/get-item db file-id)]
    (if (and file (= :file (:item-type file)) (#{:board :page} (file/file-type file))
             (flow/sub db :items.state.access/can-write-content? (:parent-id file)))
      (let [multipage (new-multipage-for db file)
            db (-> (ops/upsert-item db multipage)
                   (items/init-items-parent multipage)
                   (ops/move-item file (:item-id multipage)))]
        (add-tab db (:item-id multipage) type))
      db)))

(flow/reg-event ::convert-to-multipage convert-to-multipage)

(defn add-page-target
  "Where Add page puts a page for `item`, as [event id]: in the tabbed folder
  itself, beside a page of one, or, for a board or doc elsewhere, a new
  tabbed folder around it; nil when none applies. Original: U5h."
  [db item]
  (let [id (:item-id item)
        parent (items/get-item db (:parent-id item))
        writable? #(flow/sub db :items.state.access/can-write-content? %)]
    (cond
      (or (nil? item) (items/removed? item)) nil
      (= :multipage (:item-type item)) (when (writable? id) [::add-tab id])
      (= :multipage (:item-type parent)) (when (writable? (:item-id parent)) [::add-tab (:item-id parent)])
      (and parent (= :file (:item-type item)) (#{:board :page} (file/file-type item)) (writable? (:item-id parent)))
      [::convert-to-multipage id])))

(flow/reg-sub ::add-page-target (fn [db item-id] (add-page-target db (items/get-item db item-id))))

(flow/reg-sub ::add-page-enabled?
              ;; The original's workspace feature :multipage ("Enables creating multipages through the
              ;; Add page actions"), which its development builds turn on.
              (fn [db] (flow/sub db :workspace.state.get/feature? :multipage)))

;; ---------------------------------------------------------------------------
;; Moving pages

(defn move-page
  "Moves a page to `index` among the tabs. Original: multipage.state.dnd/drop-item."
  [db page-id index]
  (let [page (items/get-item db page-id)
        ids (vec (remove #{page-id} (flow/sub db ::page-ids (:parent-id page))))
        index (max 0 (min index (count ids)))]
    (cond
      (empty? ids) db
      (zero? index) (ops/move-item db page (:parent-id page) {:before-item-id (first ids)})
      :else (ops/move-item db page (:parent-id page) {:after-item-id (nth ids (dec index))}))))

(flow/reg-event ::move-page move-page)

(defn page-selected
  "Called when a page opens: remembers it in its tabbed folder."
  [db item]
  (if (and (#{:file :folder} (:item-type item)) (= :multipage (:item-type (items/get-item db (:parent-id item)))))
    (remember-page db (:parent-id item) (:item-id item))
    db))

(hooks/add-hook :items.state.select/did-select-item-hook ::page-selected
                (fn [db _previous item & _] (page-selected db item)))
