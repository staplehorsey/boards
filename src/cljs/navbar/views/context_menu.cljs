(ns navbar.views.context-menu
  "Context menus of navbar rows: rename, duplicate, delete and open in a new
  tab. Original: context-menu* [:navbar :file] (yyi), [:navbar :folder] (uyi,
  Z7) and [:navbar :folder-like] (main.js:247286-247320, 359347,
  359921, 463835-463880, 511733, 512092)."
  (:require [app.context-menu.views :as context-menu]
            [common.menu :refer [menu-item menu-separator]]
            [items.model :as model]
            [items.state]
            [items.state.access]
            [items.state.ops]
            [items.state.ops.copy]
            [items.state.rename]
            [items.state.select]
            [items.url]
            [items.views.titlebar.actions-menu :as actions-menu]
            [red.router :as router]
            [uni.flow :as flow :refer [<sub]]))

(defn- open-url!
  "Original: Lr."
  [url]
  (try (js/window.open url "_blank" "noopener,noreferrer")
       (catch :default e (js/console.warn "Cannot open URL" url e))))

(defn- open-in-new-tab
  "Original: uSe."
  [url title]
  [menu-item {:icon :exit-right-up-20 :title title :on-click #(open-url! url)}])

(defn- open-item-in-new-tab
  "Original: Z7."
  ([item] (open-item-in-new-tab item true))
  ([item with-type?]
   [open-in-new-tab (<sub :items.url/labeled-url item)
    (str "Open " (when with-type? (str (model/item-type-name item) " ")) "in new tab")]))

(defn- rename-item
  "Original: sSe."
  [{:keys [item context]}]
  (when (<sub :items.state.access/can-rename? (:item-id item))
    [menu-item {:title (str "Rename " (model/item-type-name item))
                :icon :pen-outline-20
                :on-click #(flow/dispatch :items.state.rename/begin-rename-item item context)}]))

(defn- duplicate-item
  "Original: oSe."
  [{:keys [item-id parent-id] :as item}]
  (when (<sub :items.state.access/can-duplicate? item-id)
    [menu-item {:icon :copy-20
                :title (str "Duplicate " (model/item-type-name item))
                :on-click (fn []
                            (let [select? (= item-id @(flow/subscribe :items.state.select/item-id))]
                              (flow/dispatch :items.state.ops.copy/copy-item item parent-id :after-orig? true
                                             :select? select?)))}]))

(defn- delete-item
  "Original: pSe."
  [{:keys [item-id] :as item}]
  (when (<sub :items.state.access/can-delete? item-id)
    [menu-item {:title (str "Delete " (model/item-type-name item))
                :icon :delete-outline-20
                :danger? true
                :on-click #(flow/dispatch :items.state.ops/remove-item item)}]))

;; Original: yyi. Team homes and their actions (Rai) and favorites (aVe)
;; don't exist locally; leaving a shared item (qSe) is a guest's.
(defmethod context-menu/context-menu* [:navbar :file] [{:keys [props]}]
  (let [{:keys [item-id in-favorites? rename-context]} props
        item (<sub :items.state/item item-id)]
    [:<>
     [rename-item {:item item :context rename-context}]
     (when-not in-favorites? [duplicate-item item])
     (when (and (:parent-id item) (not in-favorites?)) [delete-item item])
     [actions-menu/leave-item item]
     [menu-separator]
     [actions-menu/export-item item]
     [menu-separator]
     [open-item-in-new-tab item]]))

;; Original: [:navbar :folder], with uyi.
(defmethod context-menu/context-menu* [:navbar :folder] [{:keys [props]}]
  (let [{:keys [item-id in-favorites? rename-context]} props
        item (<sub :items.state/item item-id)
        actions (cond-> []
                  (<sub :items.state.access/can-rename? item-id) (conj [rename-item {:item item :context rename-context}])
                  (not in-favorites?) (conj [delete-item item]))]
    [:div
     (when (seq actions) (into [:<>] (conj actions [menu-separator])))
     [actions-menu/leave-item item]
     [actions-menu/export-item item]
     [actions-menu/import-item item]
     [menu-separator]
     [open-item-in-new-tab item]]))

;; The My boards header: the reference build's local backup menu
;; (localBackupMenu over context-menu* [:navbar :section], src/bridge.js),
;; as .boards files.
(defmethod context-menu/context-menu* [:navbar :section] [_]
  [actions-menu/local-backup-menu])

;; Original: [:navbar :folder-like] (ASe), for link rows such as Trash.
(defmethod context-menu/context-menu* [:navbar :folder-like] [{:keys [props]}]
  (let [item (<sub :items.state/item (:item-id props))]
    (if item
      [open-item-in-new-tab item false]
      [open-in-new-tab (str js/window.location.origin (router/path (:route props))) "Open in new tab"])))
