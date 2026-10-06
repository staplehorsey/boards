(ns file.titlebar.views
  "The titlebar of a file (board or doc). Original: file.titlebar.views
  (Qgi/Lgi/Ogi, main.js:350057-350490 and 505494-505520)."
  (:require [app.api]
            [command.registry :as registry]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [file.model :as file]
            [items.export.state]
            [items.export.views :as export-views]
            [items.model :as model]
            [items.share.views]
            [items.state.ops]
            [items.state.select]
            [items.trash.state]
            [items.views.titlebar :as titlebar]
            [red.content-size]
            [theme.editor.views]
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
    ;; The favorites star (xgi) shows only with the workspace's favorites pinlist, an item the local
    ;; library never creates (the reference shows none either). The sync indicator (n3h) is hidden in
    ;; the local app; the host reports saves instead.
    ]])

(defn- viewers
  "Other people viewing the file, and the connection status. Original: aei."
  [_item-id]
  ;; TODO(server): viewer avatars and the follow menu need the realtime presence of other
  ;; viewers; the local app has none, so only the (empty) slot renders.
  [titlebar/group nil])

(defn- export-button
  "Export in the former Share position, as the local host adapter restores it
  (src/bridge.js over the original ngi). Only boards export."
  [{:keys [item]}]
  (let [selected (<sub :items.state.select/item)
        ref (react/use-ref nil)]
    (when (or (nil? selected) (= :board (file/file-type selected)))
      ;; Original: the share menu (Vfi), opened with {:initial-tab :export}; here the Export
      ;; dialog (items.export.*) sits beside lane G's Share button.
      [:<>
       ;; The commands the original registers beside the button (jgi-mgi, without Share and Embed).
       [registry/command {:id :export-item :title "Export…" :icon :download-20 :category :file :shortcut "shift-defmod-e"
                          :on-invoke-event [:items.export.state/show-export-menu {:initial-tab :export}]}]
       [registry/command {:id :print-item :title "Print…" :icon :print-20 :category :file :shortcut "defmod-p"
                          :on-invoke-fn export-views/print!}]
       [titlebar/group-button {:tooltip "Export board or selection"
                               :tooltip-delay 0
                               :selected? (boolean (<sub :items.export.state/open?))
                               :data-wc "share-menu-button"
                               :ref ref
                               :on-click #(if (<sub :items.export.state/open?)
                                            (flow/dispatch :items.export.state/hide-export-menu)
                                            (flow/dispatch :items.export.state/show-export-menu {:initial-tab :export}))}
        [icon {:icon :download-20}]
        "Export"]
       [export-views/export-menu]])))

(defn- restore-button
  "Restores a trashed item. Original: pgi."
  [{:keys [item]}]
  [titlebar/group-button {:tooltip (str "Restore this " (model/item-type-name item))
                          :on-click #(flow/dispatch :items.state.ops/restore-items [(:item-id item)])}
   [icon {:icon :restore-20 :style {:margin-right "4px"}}]
   "Restore"])

(defn- deleted-chip
  "Says the item is in the Trash. Original: egi (Xfi)."
  [{:keys [item]}]
  [titlebar/group
   [tooltip {:tooltip (str "This " (model/item-type-name item) " is deleted") :alignment :bottom :distance 13}
    [:div {:class "us-a7f9494e us-14f4df34 us-095ad1d2 us-18c54492 us-65cc9983 us-fb929093 us-ef80daba"}
     [icon {:icon :delete-outline-16}]
     [:div {:class "us-65b66b62 us-55dfc0f6"} "Deleted"]]]])

(defn- share
  "Original: ogi."
  [{:keys [item]}]
  ;; TODO(port): limited access (cgi), view-only, locked and comment-only chips.
  (when (<sub :app.api/logged-in?)
    (if (<sub :items.trash.state/item-or-parent-removed? (:item-id item))
      [:<> [restore-button {:item item}] [deleted-chip {:item item}]]
      [:<>
       [items.share.views/share-button {:item item}]
       [:f> export-button {:item item}]])))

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
  ;; The original also has the template banner (ugi: logged-in, mini layouts only), plan limits (Jgi),
  ;; backlinks (Fhj, the server's link index) and the agent button (rdi): none shows in the
  ;; reference locally; the log in buttons (hte) are for visitors.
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
   ;; TODO(port): Pgi dims the bar while an image is cropped, with image cropping
   ;; (board.image.crop, not ported: see board.image.state).
   ])

(defmulti titlebar*
  "Original: file.titlebar.views/titlebar*."
  (fn [item] (file/file-type item)))
(defmethod titlebar* :default [item] [file-titlebar item])

;; Sandbox edits (cei) don't exist here: there are no sandboxes, every board is in a workspace.
(defmethod titlebar/titlebar* :file [{:keys [item]}] [titlebar* item])
