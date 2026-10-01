(ns items.views.content
  "An item pane's content: error states, the content wrapper, and
  content* by item type. Original: nBi/iBi/hBi/$fh (main.js:361418, 494114)."
  (:require [app.pane.views :as pane-views]
            [items.state :as items]
            [items.state.select :as select]
            [file.sidebar.views :as sidebar]
            [items.views.cmd :as cmd]
            [items.views.meta :as meta]
            [items.views.titlebar :as titlebar]
            [icon.state]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defmulti error*
  "Full-pane message for an error key (:not-found, :item-deleted, …)."
  (fn [error & _] error))

;; TODO(port): the error pages (jBi methods, main.js:494129, 512115-512437).
(defmethod error* :default [_ & _] nil)

(defmulti content*
  "An item's main content, by item type."
  (fn [item & _] (:item-type item)))

(defmethod content* :default [item & _]
  (js/console.error (str "Item has an unrecognized item type: " (:item-type item)) (clj->js item))
  [error* :not-found])

(defmulti parent-content*
  "Chrome a parent draws around a child's content (e.g. a tabbed folder), by
  the parent's item type."
  (fn [{:keys [parent-id]} & _] (<sub ::items/item-f parent-id :item-type)))

(defmethod parent-content* :default [_ & children] (into [:<>] children))

(defmulti wrap-in-parent-content?
  (fn [{:keys [parent-id]}] (<sub ::items/item-f parent-id :item-type)))

(defmethod wrap-in-parent-content? :default [_] false)
(defmethod wrap-in-parent-content? :file [_] false)
;; TODO(port): true for tabbed folders (:folder.state.tabbed-layout/display-folder-as-tabbed?).
(defmethod wrap-in-parent-content? :folder [_] false)

(def content-wrapper-class (str (gensym "content-wrapper")))

(defn content-wrapper
  "The pane's main region. Original: hBi."
  [& children]
  ;; TODO(port): the error boundary around the content ($W.gSm, context :item).
  [:div {:class (cx content-wrapper-class (css :display :flex :flex 1 :position :relative :background-color (v :bg-canvas)))
         :role :main}
   (into [:<>] children)])

(defn item-content
  "Original: $fh."
  [item-id {:keys [wrap-content?] :as opts}]
  (when-let [item (<sub ::items/item item-id)]
    ;; TODO(port): JY (item-ids to keep loaded) and kEe (subscriptions) around the content.
    (if wrap-content?
      [parent-content* {:item-id (:item-id item) :parent-id (:parent-id item)} [content* item opts]]
      [content* item opts])))

(defn- favicon
  "Shows the item's icon as the page icon while its pane is active.
  Original: OBe/NBe (items.views.meta/favicon and favicon-color).
  TODO(port): the icon index (match-icon) and rendering the icon into the
  favicon link; without the index the icon has no partition, so this only
  asks the icon library for it, as the original does."
  [item-id]
  (when (not (false? (:active? (react/use-context pane-views/pane-context))))
    (when-let [item (<sub ::items/item item-id)]
      (when (meta/default-icon-name item)
        (<sub :icon.state/icon-svg nil (meta/default-icon-name item))
        nil))))

(defn- pane-item-content
  "Original: iBi."
  [{:keys [item-id opts]}]
  (let [parent-id (<sub ::items/item-f item-id :parent-id)
        wrap? (wrap-in-parent-content? {:item-id item-id :parent-id parent-id})
        opts (assoc opts :wrap-content? wrap?)]
    ;; TODO(port): the pane overlay (CBh), the modal (FBe), keyboard shortcuts
    ;; (cBg) and password prompt (nzi).
    ;; The titlebar also hides on an unidentified condition (Zzd).
    [:<>
     ^{:key "content"} [content-wrapper
                        [item-content item-id opts]
                        (when (<sub ::select/selected-item-id? item-id) [sidebar/sidebar])]
     (when-not wrap? ^{:key "titlebar"} [titlebar/titlebar item-id])
     ^{:key "favicon"} [:f> favicon item-id]
     ^{:key "commands"} [cmd/commands item-id]]))

(defn pane-item
  "Original: nBi."
  [{:keys [item-id] :as pane}]
  ;; TODO(port): load errors (n$b) and deleted items (Cgc) show error pages.
  (when (<sub ::items/item item-id)
    [pane-item-content pane]))

(defmethod pane-views/pane-content* :item [pane] [pane-item pane])
