(ns board.present.primary.state
  "Presenting from the board's main viewport: the present panel (the file
  sidebar :board.present.primary.state/outline), views highlighted from it,
  starting and stopping (with full screen). Kept under ::root in the selected
  file's working copy. Original: board.present.primary.state
  (main.js:241389-241457, 461223-461288)."
  (:require [board.actionbar.state]
            [board.group.object.state]
            [board.multiplayer.api]
            [board.present.api :as api]
            [board.present.state :as present]
            [board.selection.state :as selection]
            [board.toolbar.api]
            [board.viewport.main.state :as main]
            [file.sidebar.state :as sidebar]
            [file.state.titlebar]
            [items.state]
            [items.state.select :as select]
            [navbar.api]
            [uni.flow :as flow]
            [workspace.state.user-item :as user-item]))

(defn- woc-path [db] [:items (select/item-id db) :woc])

(flow/reg-sub ::root (fn [db] (get-in db (conj (woc-path db) ::root))))

(defn- update-root
  "Original: bAd."
  [db f & args]
  (apply update-in db (conj (woc-path db) ::root) f args))

(flow/reg-sub ::present-in-fullscreen?
              ;; Original: eAd.
              (fn [{:keys [fullscreen-supported? user-item]}]
                (and fullscreen-supported? (get-in user-item [:data :presentation :fullscreen?] true)))
              {:fullscreen-supported? [::present/fullscreen-supported?]
               :user-item [::user-item/active-workspace-user-item]})

(defn set-present-in-fullscreen
  "Original: fAd."
  [db fullscreen?]
  (user-item/assoc-in-active-workspace-user-item-data db [:presentation :fullscreen?] fullscreen?))

(flow/reg-event ::set-present-in-fullscreen set-present-in-fullscreen)

(defn- fullscreen-supported? [db] (flow/sub db ::present/fullscreen-supported?))

(defn enter-fullscreen
  "Original: iAd."
  [db]
  (present/enter-fullscreen! :exit-callback #(flow/dispatch-sync ::stop-presenting))
  (set-present-in-fullscreen db true))

(defn exit-fullscreen
  "Original: jAd."
  [db]
  (present/exit-fullscreen!)
  (set-present-in-fullscreen db false))

(flow/reg-event ::enter-fullscreen enter-fullscreen)
(flow/reg-event ::exit-fullscreen exit-fullscreen)

(defn open-sidebar
  "Original: rAd."
  [db & [args]]
  (sidebar/show-sidebar db ::outline (merge {:min-width 360} args)))

(defn close-sidebar
  "Original: J7h."
  [db & {:keys [dispatch-after-close]}]
  (sidebar/close-sidebar db :dispatch-after-close dispatch-after-close))

(flow/reg-event ::open-sidebar open-sidebar)
(flow/reg-event ::close-sidebar close-sidebar)

(flow/reg-sub ::sidebar-open? (fn [open?] open?) [::sidebar/sidebar-open? ::outline])

(defn update-highlighted-view-ids
  "Original: mAd."
  [db f id]
  (update-root db update :highlighted-ids #(f (or % #{}) id)))

(flow/reg-event ::update-highlighted-view-ids update-highlighted-view-ids)

(flow/reg-sub ::highlighted-view-id (fn [root] (first (:highlighted-ids root))) [::root])
(flow/reg-sub ::highlighted-view-id? (fn [id view-id] (= id view-id)) [::highlighted-view-id])
(flow/reg-sub ::highlighted-rect
              ;; Original: pAd.
              (fn [v] (:rect v))
              [::present/view [::main/selected-file-viewport-key] [::highlighted-view-id]])

(defn- start-slide-id
  "The view holding the selected object (or the active group), unless
  skipped. Original: qAd."
  [db {:keys [file-id] :as vk}]
  (let [object (or (flow/sub db ::selection/single-selected-object vk)
                   (some->> (flow/sub db :board.group.object.state/active-group-id vk)
                            (flow/sub db :items.state/item)))
        chain (when object
                (loop [o object chain []]
                  (if o
                    (recur (get-in db [:items file-id :woc :items (get-in o [:data :parent-object-id])]) (conj chain o))
                    chain)))
        v (some #(flow/sub db ::present/view vk (:item-id %)) chain)]
    (when (and v (not (:skip? v))) (:view-id v))))

(defn start-presenting
  "Closes the present panel, then presents from the selected object's view,
  in full screen if wanted. Original: YHh."
  [db & {:keys [no-fullscreen?]}]
  (let [vk (flow/sub db ::main/selected-file-viewport-key)
        slide-id (start-slide-id db vk)
        db (-> (selection/unselect-objects db vk)
               (board.group.object.state/set-active-group-id vk nil))
        db (if (and (flow/sub db ::present-in-fullscreen?) (not no-fullscreen?)) (enter-fullscreen db) db)]
    (close-sidebar db :dispatch-after-close [::present/start-presenting vk slide-id])))

(defn stop-presenting
  "Stops, leaving full screen, and reopens the present panel on the slide.
  Original: hAd."
  [db]
  (let [vk (flow/sub db ::main/selected-file-viewport-key)
        slide-id (flow/sub db ::present/current-slide-id vk)]
    (when (fullscreen-supported? db) (present/exit-fullscreen!))
    (open-sidebar (present/stop-presenting db vk)
                  {:dispatch-after-open [::present/navigate-to vk slide-id]})))

(flow/reg-event ::start-presenting start-presenting)
(flow/reg-event ::stop-presenting stop-presenting)

(flow/reg-sub ::primary-viewport-presenting?
              ;; Original: sAd.
              identity [::api/presenting? [::main/selected-file-viewport-key]])

;; While the main viewport presents, the app's chrome hides. Original: the cs
;; registrations of :board.present.primary.state/presenting? (main.js:461289).
;; The multiplayer cursors and object overlays hide too (pWc, oWc). The
;; version and desktop-links popups (xgb, Czd) don't exist in the local app.
(doseq [sub [:file.state.titlebar/hide-titlebar? :board.actionbar.state/force-hide-actionbar?
             :board.toolbar.api/force-hide-toolbar? :navbar.api/force-hide-navbar?
             :board.multiplayer.api/force-hide-cursors? :board.multiplayer.api/force-hide-object-overlays?]]
  (flow/reg-multi-sub-input sub ::presenting? [::primary-viewport-presenting?]))
