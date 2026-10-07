(ns board.sidebar.templates.state
  "The \"Start with a template\" sidebar: beside a new, empty board it lists
  suggested templates to start from, with a button to browse them all and a
  setting to stop showing it. Closing it by hand the first time shows a tip by
  the toolbar's template button. Original: board.sidebar.templates.state
  (pYg show-sidebar-if-necessary, dYg show-templates-sidebar, ZXg init).
  What turns it on is the user's show-template-sidebar feature; the user's
  settings keep skip-board-templates (\"Always show for new boards\" unchecked)
  and empty-board-template-tourtip-seen?.
  The suggestions are templates from the user's own library (template.state):
  the most recently used first, then the newest. The original takes the newest
  from the templates service's standard library, which has no local copy: the
  user's library stands in for it."
  (:require [account.state.user :as user]
            [account.userevent.state :as userevent]
            [board.sidebar.templates.model :as model]
            [board.template.state :as browser]
            [board.viewport.state]
            [file.sidebar.state :as sidebar]
            [items.state :as items]
            [items.state.select :as select]
            [red.content-size]
            [template.state :as template]
            [template.state.importer :as importer]
            [uni.flow :as flow]))

(def sidebar-key
  "The sidebar's id in the file sidebar. Original: board.sidebar.templates.state/templates."
  ::templates)

(def sidebar-width 270)

(def ^:private source
  "Where the template browser and the import are opened from, for tracking. Original: $Mh."
  :empty-board-suggestions)

;; ---------------------------------------------------------------------------
;; The user's settings

(flow/reg-sub ::root ::root)

(flow/reg-sub ::skip?
              ;; The user does not want the sidebar on new boards. Original: Ogl.
              (fn [user-data] (boolean (:skip-board-templates user-data)))
              [::user/user-data])

(flow/reg-sub ::tourtip-seen?
              (fn [user-data] (boolean (:empty-board-template-tourtip-seen? user-data)))
              [::user/user-data])

(defn set-skip
  "Sets whether the sidebar stays away from new boards. Original: bYg."
  [db skip?]
  (user/update-user-data db [:skip-board-templates] skip?))

(flow/reg-event ::set-skip set-skip)

(defn set-tourtip-seen
  "Original: yYg."
  [db seen?]
  (user/update-user-data db [:empty-board-template-tourtip-seen?] seen?))

(flow/reg-event ::set-tourtip-seen set-tourtip-seen)

;; ---------------------------------------------------------------------------
;; The tip by the toolbar's template button

(flow/reg-sub ::user-closed-sidebar-first-time? (fn [root] (:user-closed-sidebar-first-time? root)) [::root])

(defn set-user-closed-sidebar-first-time
  "Original: vYg."
  [db closed?]
  (assoc-in db [::root :user-closed-sidebar-first-time?] closed?))

(flow/reg-event ::set-user-closed-sidebar-first-time set-user-closed-sidebar-first-time)

(flow/reg-sub ::viewport-tall-enough-for-tourtip?
              (fn [{:keys [height]}] (model/tall-enough? height))
              [:red.content-size/viewport-size])

(flow/reg-sub ::show-tourtip?
              ;; Original: uYg.
              (fn [{:keys [closed? tall?]}] (model/show-tourtip? closed? tall?))
              {:closed? [::user-closed-sidebar-first-time?] :tall? [::viewport-tall-enough-for-tourtip?]})

(defn show-tourtip-if-not-seen
  "Original: zYg."
  [db]
  (if (flow/sub db ::tourtip-seen?) db (set-user-closed-sidebar-first-time db true)))

(flow/reg-event ::show-tourtip-if-not-seen show-tourtip-if-not-seen)

;; ---------------------------------------------------------------------------
;; The board and the templates

(flow/reg-sub ::board-objects
              ;; The live objects of the board. Original: lYg.
              (fn [db file-id]
                (->> (vals (get-in db [:items file-id :woc :items]))
                     (filter #(and (= :object (:item-type %)) (not (:deleted %)))))))

(flow/reg-sub ::board-object-count (fn [objects _file-id] (count objects))
              (fn [file-id] [::board-objects file-id]))

(flow/reg-sub ::board-empty? (fn [objects _file-id] (empty? objects))
              (fn [file-id] [::board-objects file-id]))

(flow/reg-sub ::available-templates
              ;; The templates that can go into the board. Original: gYg.
              (fn [templates _file-id] templates)
              (fn [_file-id] [::template/templates]))

(flow/reg-sub ::recent-template-ids
              ;; Original: zOc: the workspace's last used templates, newest first.
              (fn [db]
                (get-in (items/get-item db (:workspace-id (items/get-item db (select/item-id db)))) [:data :recent-templates])))

(flow/reg-sub ::suggested-templates
              (fn [{:keys [available recent-ids]} _file-id] (model/suggestions available recent-ids))
              (fn [file-id] {:available [::available-templates file-id] :recent-ids [::recent-template-ids]}))

(flow/reg-sub ::importing-template? (fn [root] (boolean (:importing-template? root))) [::root])

(defn set-importing-template
  "Original: WXg."
  [db importing?]
  (assoc-in db [::root :importing-template?] importing?))

(flow/reg-event ::set-importing-template set-importing-template)

;; ---------------------------------------------------------------------------
;; Showing it

(defn show-templates-sidebar
  "Opens the sidebar. Original: dYg."
  [db & _]
  (sidebar/show-sidebar db sidebar-key {:min-width sidebar-width}))

(flow/reg-event ::show-templates-sidebar show-templates-sidebar)

(defn- show-for?
  "Whether the new board `file-id` gets the sidebar: for a user with the feature
  and the setting on, on an empty board that wasn't made from a template or by a
  tool of its own, which templates can be added to. Original: pYg's conditions."
  [db file-id]
  (let [item (items/get-item db file-id)]
    (boolean (and (:logged-in? db)
                  (flow/sub db ::user/feature? :show-template-sidebar)
                  (not (flow/sub db ::skip?))
                  (not (get-in item [:data :created-from-template?]))
                  (flow/sub db ::board-empty? file-id)
                  (not (keyword? (get-in item [:data :on-create-board-handler-key])))
                  (flow/sub db :board.template.state/show-pri-tool?)))))

(defn show-sidebar-if-necessary
  "Original: pYg, on opening a board."
  [db {:keys [file-id]}]
  (if (show-for? db file-id) (show-templates-sidebar db) db))

(flow/reg-event ::show-sidebar-if-necessary show-sidebar-if-necessary)

;; ---------------------------------------------------------------------------
;; Using it

(defn track-open
  "Original: YXg."
  [db]
  (userevent/track db :opened-template-sidebar {:source :empty-board}))

(flow/reg-event ::track-open track-open)

(defn track-close
  "Original: KYg."
  [db]
  (userevent/track db :closed-template-sidebar {:source :empty-board :always-show? (not (flow/sub db ::skip?))}))

(flow/reg-event ::track-close track-close)

(defn init
  "The sidebar is up: nothing is being added yet. Original: ZXg (with XXg, which
  loads the standard templates, and YXg)."
  [db]
  (-> db (set-importing-template false) track-open))

(flow/reg-event ::init init)

(defn import-template
  "Adds `template` to the board `file-id` and puts the sidebar away. Original: FYg."
  [db file-id template]
  (-> (set-importing-template db true)
      (sidebar/close-sidebar)
      (importer/import-template {:file-id file-id :template-id (:item-id template) :source source})
      (userevent/track :use-template {:source source})))

(flow/reg-event ::import-template import-template)

(defn preview-template
  "Opens the template browser at `template`. Original: CYg."
  [db file-id template]
  (-> (browser/open-browser db {:source source :file-id file-id :template-id (:item-id template)})
      (userevent/track :preview-template {:source source})))

(flow/reg-event ::preview-template preview-template)

(defn browse-all-templates
  "Opens the template browser. Original: fYg."
  [db file-id]
  (browser/open-browser db {:source source :file-id file-id}))

(flow/reg-event ::browse-all-templates browse-all-templates)
