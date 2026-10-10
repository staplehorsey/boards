(ns file.titlebar.views
  "The titlebar of a file (board or doc). Original: file.titlebar.views
  (Qgi/Lgi/Ogi, main.js:350057-350490 and 505494-505520)."
  (:require [app.api]
            [command.registry :as registry]
            [common.backlinks.views :as backlinks-views]
            [file.titlebar.viewers :as viewer-bar]
            [common.icon :refer [icon]]
            [common.tooltip :refer [tooltip]]
            [board.image.crop.editing :as crop-editing]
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
            [app.pane.layout.state]
            [app.pane.views :as pane-views]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- left-side
  "Original: Lgi."
  [item]
  ;; A narrow pane (beside the agent or the inbox) clips the icon and the title's buttons
  ;; rather than letting them run under the right side's buttons.
  [:div {:class (cx (css :display :flex :align-items :center :flex 1 :min-width 0)
                    (when (pane-views/narrower-than? 600) (css :overflow :hidden)))}
   [:f> titlebar/breadcrumbs {:item item}]
   [titlebar/item-icon {:item item}]
   [:div {:class (css :display :flex :align-items :center :flex 1 :min-width 0 :width 0)}
    [titlebar/title {:item item :shrink? true}]
    [titlebar/more {:item item}]
    ;; The favorites star (xgi) and the sync indicator (n3h) show with a server; the local library
    ;; has no account, and the host reports its saves instead.
    [titlebar/favorite-star {:item item}]
    [titlebar/sync-indicator]]])

(defn- viewers
  "Other people viewing the file (avatars and the follow menu). Original: aei.
  The local app has no other viewers, so only the (empty) slot renders."
  [item-id]
  (if (app.api/server-mode?)
    [viewer-bar/slot item-id]
    [titlebar/group nil]))

(defn- export-button
  "Export in the former Share position, as the local host adapter restores it
  (src/bridge.js over the original ngi). Only boards export."
  [{:keys [item]}]
  (let [selected (<sub :items.state.select/item)
        ref (react/use-ref nil)]
    (when (or (nil? selected) (= :board (file/file-type selected)))
      ;; Original: the share menu (Vfi), opened with {:initial-tab :export}; here the Export
      ;; dialog (items.export.*) sits beside the Share button.
      [:<>
       [kb/bindings {"defmod-shift-e" #(do (flow/dispatch :items.export.state/show-export-menu {:initial-tab :export}) true)}]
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

(defn- limited-chip
  "Says what someone with limited access can do in place of the Share button: the View or
  Comment chip. Original: cgi, with Zfi and bgi (Xfi). The Locked chip ($fi) is for locked
  files, which the app has no way to lock."
  [{:keys [item]}]
  (let [view? (not= :comment (:access item))
        thing (str "this " (model/item-type-name item))]
    [titlebar/group
     [tooltip {:tooltip (if view? (str "You can only view " thing ".") (str "You can only comment on " thing))
               :alignment :bottom :distance 13}
      [:div {:class "us-a7f9494e us-14f4df34 us-095ad1d2 us-18c54492 us-65cc9983 us-fb929093"}
       [icon {:icon (if view? :eye-16 :comment-outline-16) :color "var(--us-fg-subtler-5522f09d)"}]
       [:div {:class "us-65b66b62 us-55dfc0f6"} (if view? "View" "Comment")]]]]))

(defn- share
  "Original: ogi."
  [{:keys [item]}]
  (when (<sub :app.api/logged-in?)
    (cond
      (<sub :items.trash.state/item-or-parent-removed? (:item-id item))
      [:<> [restore-button {:item item}] [deleted-chip {:item item}]]

      ;; Limited access (tgc): the chip replaces the Share button. Export stays, as the local host
      ;; adapter restores it beside the share menu.
      (contains? #{:read :view :comment} (:access item))
      [:<> [limited-chip {:item item}] [:f> export-button {:item item}]]

      :else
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
       ;; Original: Aue: defmod-f searches the open file, defmod-j and defmod-shift-f everything.
       [kb/bindings {"defmod-j" #(do (search.views/toggle!) true)
                     "defmod-shift-f" #(do (search.views/toggle!) true)
                     "defmod-f" #(when-let [id (flow/<sub :app.pane.layout.state/active-item-id)]
                                   (flow/dispatch :search.state.combined-menu/open-file-search id)
                                   true)}]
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
  ;; The original also has the template banner (ugi: logged-in, mini layouts only) and plan limits
  ;; (Jgi): neither shows in the reference locally; the log in buttons (hte) are for visitors.
  [titlebar/right-side
   [viewers (:item-id item)]
   [share {:item item}]
   [titlebar/item-type-actions* {:item item}]
   (when (contains? #{:board :page} (file/file-type item)) [backlinks-views/button item])
   [search-button]
   [titlebar/agent-button]])

(defn right-side-for
  "The right of a tabbed folder's titlebar, for the page it shows (or the
  folder itself): as a file's, without the backlinks. Original: RHi."
  [item]
  [titlebar/right-side
   [viewers (:item-id item)]
   [share {:item item}]
   [titlebar/item-type-actions* {:item item}]
   [search-button]
   [titlebar/agent-button]])

(defn- file-titlebar
  "Original: Qgi."
  [item]
  [titlebar/bar (if (contains? #{:board :page} (file/file-type item))
                  {:class (css :box-shadow (v :titlebar-shadow-canvas))}
                  {})
   [:f> left-side item]
   [right-side item]
   ;; Pgi: dims the bar while an image is cropped.
   (when (<sub ::crop-editing/editing)
     [:div {:class "us-29a0b051 us-2c0f3c06 us-a7b331c0 us-4286499f us-44a0e978 us-30a742ee"}])])

(defmulti titlebar*
  "Original: file.titlebar.views/titlebar*."
  (fn [item] (file/file-type item)))
(defmethod titlebar* :default [item] [file-titlebar item])

;; Sandbox edits (cei) don't exist here: there are no sandboxes, every board is in a workspace.
(defmethod titlebar/titlebar* :file [{:keys [item]}] [titlebar* item])
