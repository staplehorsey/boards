(ns file.titlebar.views
  "The titlebar of a file (board or doc). Original: file.titlebar.views
  (Qgi/Lgi/Ogi, main.js:350057-350490 and 505494-505520)."
  (:require [app.api]
            [common.icon :refer [icon]]
            [file.model :as file]
            [items.share.state]
            [items.share.views :as share-views]
            [items.state.select]
            [items.trash.state]
            [items.views.titlebar :as titlebar]
            [red.content-size]
            [red.keyboard.views :as kb]
            [search.state.combined-menu]
            [search.views]
            [red.react :as react]
            [uni.core :refer [css]]
            [uni.flow :as flow :refer [<sub]]))

(defn- left-side
  "Original: Lgi."
  [item]
  [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0)}
   [:f> titlebar/breadcrumbs {:item item}]
   [titlebar/item-icon {:item item}]
   [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0 :width 0)}
    [titlebar/title {:item item :shrink? true}]
    [titlebar/more {:item item}]
    ;; TODO(port): the favorites star (xgi), shown with a favorites pinlist.
    ;; The sync indicator (n3h) is hidden in the local app; the host reports
    ;; saves instead.
    ]])

(defn- viewers
  "Other people viewing the file, and the connection status. Original: aei."
  [_item-id]
  ;; TODO(port): viewer avatars and the follow menu; the local app has no
  ;; other viewers, so only the (empty) slot renders.
  [titlebar/group nil])

(defn- export-button
  "Export in the former Share position, as the local host adapter restores it
  (src/bridge.js over the original ngi). Only boards export."
  [{:keys [item]}]
  (let [selected (<sub :items.state.select/item)
        ref (react/use-ref nil)]
    (when (or (nil? selected) (= :board (file/file-type selected)))
      ;; Original: the share menu (Vfi), opened with :items.share.state/show-share-menu
      ;; {:initial-tab :export}; the local build's has the Export and Print tabs.
      [:<>
       [titlebar/group-button {:tooltip "Export board or selection"
                               :tooltip-delay 0
                               :selected? (boolean (<sub :items.share.state/open?))
                               :data-wc "share-menu-button"
                               :ref ref
                               :on-click #(if (<sub :items.share.state/open?)
                                         (flow/dispatch :items.share.state/hide-share-menu)
                                         (flow/dispatch :items.share.state/show-share-menu {:initial-tab :export}))}
        [icon {:icon :download-20}]
        "Export"]
       [share-views/share-menu]])))

(defn- share
  "Original: ogi."
  [{:keys [item]}]
  ;; TODO(port): trashed items (egi) and limited access (cgi).
  (when (and (<sub :app.api/logged-in?)
             (not (<sub :items.trash.state/item-or-parent-removed? (:item-id item))))
    [:f> export-button {:item item}]))

(defmulti file-type-actions*
  "Actions on the right for a file type. Original: file-type-actions* (Lfn)."
  (fn [{:keys [item]}] (file/file-type item)))
(defmethod file-type-actions* :default [_] nil)

(defmethod titlebar/item-type-actions* :file [{:keys [item] :as props}]
  ;; The original also requires a logged-in, non-sandbox user who isn't editing
  ;; in a sandbox (Ev, lB, uG).
  (when (<sub :app.api/logged-in?)
    [file-type-actions* props]))

(defn search-button
  "Opens the global search. Original: Kgi."
  []
  (when (and (<sub :app.api/logged-in?) (not (<sub :red.content-size/mini?)))
    (let [open? (<sub :search.state.combined-menu/open?)]
      [:<>
       [kb/bindings {"defmod-j" #(do (search.views/toggle!) true)}]
       [titlebar/group-button {:aria {:label "Search" :expanded (boolean open?)}
                               :tooltip "Search"
                               :shortcut "defmod-j"
                               :selected? (boolean open?)
                               :on-click search.views/toggle!}
        [icon {:icon :search-20}]]
       [search.views/search-popup]])))

(defn- right-side
  "Original: Ogi."
  [item]
  ;; TODO(port): templates (ugi), plan limits (Jgi), backlinks (Fhj) and the
  ;; agent button (rdi); the log in buttons (hte) are for visitors.
  [titlebar/right-side
   [viewers (:item-id item)]
   [share {:item item}]
   [titlebar/item-type-actions* {:item item}]
   [search-button]])

(defn- file-titlebar
  "Original: Qgi."
  [item]
  [titlebar/bar (if (contains? #{:board :page} (file/file-type item))
                  {:class (css :box-shadow (v :titlebar-shadow-canvas))}
                  {})
   [left-side item]
   [right-side item]
   ;; TODO(port): dims the bar while cropping an image (Pgi).
   ])

(defmulti titlebar*
  "Original: file.titlebar.views/titlebar*."
  (fn [item] (file/file-type item)))
(defmethod titlebar* :default [item] [file-titlebar item])

;; Sandbox edits (cei) don't exist here: there are no sandboxes, every board is in a workspace.
(defmethod titlebar/titlebar* :file [{:keys [item]}] [titlebar* item])
