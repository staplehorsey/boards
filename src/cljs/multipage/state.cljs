(ns multipage.state
  "Tabbed folders (:multipage items): a titled item whose children, boards,
  are its pages, shown one at a time under a row of tabs. Opening one opens a
  page. Original: multipage.state (redirect-tab-id, display-item-as-child?,
  add-page), multipage.state.tab (selected-tab-id) and the multipage entries
  of items.model, items.state.select and file.model.

  The original keeps the tab shown per pane and per user in the tab root
  (multipage.state.tab/root); here the last page opened is remembered per
  tabbed folder:

      {::selected-tab {multipage-id page-id}}"
  (:require [file.model :as file]
            [file.state.create :as create]
            [items.model :as model]
            [items.model.tree :as tree]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.select :as select]
            [items.state.tree]
            [items.url]
            [red.hooks :as hooks]
            [red.router]
            [uni.flow :as flow]))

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

(defn add-page
  "Adds a board to the tabbed folder and opens it. Original: multipage.state.pages/add-page."
  [db multipage-id]
  (let [parent (items/get-item db multipage-id)]
    (create/create-file db (file/new-file parent :board {}) {:from :multipage-tabs} {:replace-visit? true})))

(flow/reg-event ::add-page add-page)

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
