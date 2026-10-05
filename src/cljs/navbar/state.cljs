(ns navbar.state
  "The left sidebar (navbar): visibility, pinning, width, and which items are
  expanded. Pinned visibility and width are remembered in localStorage and in
  the workspace user item, like the original (keys whPin, whNPV, whNW)."
  (:require [app.context-menu.state]
            [app.api]
            [app.root.state]
            [cljs.reader]
            [desktop.state]
            [items.state.rename]
            [items.state.user-items :as user-items]
            [navbar.api]
            [notifications.state]
            [reagent.core :as r]
            [red.content-size]
            [red.platform :as platform]
            [red.storage :as storage]
            [uni.flow :as flow]
            [workspace.state.get]
            [workspace.state.user-item :as workspace-user-item]))

(def default-width 306)

;; Resizing

(defn set-resizing [db resizing?]
  (-> (assoc db ::resizing? resizing?)
      (cond-> resizing? (assoc :app.root.state/cursor :ew-resize)
              (not resizing?) (dissoc :app.root.state/cursor))))

(flow/reg-event ::set-resizing set-resizing)
(flow/reg-sub ::resizing? ::resizing?)
(flow/reg-event ::set-did-resize (fn [db did-resize?] (assoc db ::did-resize? did-resize?)))
(flow/reg-sub ::did-resize? ::did-resize?)

;; Pinning

(defn set-pin-navbar' [db pin?] (assoc db ::pin-navbar? pin?))
(flow/reg-event ::set-pin-navbar' set-pin-navbar')
(flow/reg-sub ::pin-navbar?' ::pin-navbar?)

(defn set-pin-navbar [db pin?]
  (storage/set-edn "whPin" pin?)
  (cond-> (set-pin-navbar' db pin?)
    (not pin?) (assoc ::last-unpinned-at (js/Date.))))

(flow/reg-event ::set-pin-navbar set-pin-navbar)

(defn pin-navbar?
  "Whether the navbar is pinned open. On first use it is read from
  localStorage (migrating the older per-workspace key) and stored in the db."
  [{:keys [pin? workspace-id]}]
  (if (some? pin?)
    pin?
    (let [per-workspace-key (str "whPin-" workspace-id)
          per-workspace (storage/get-item per-workspace-key)
          stored (try (cljs.reader/read-string (or (storage/get-item "whPin") per-workspace))
                      (catch :default _ nil))
          pin? (if (boolean? stored) stored true)]
      (when per-workspace
        (storage/remove-item per-workspace-key)
        (storage/set-edn "whPin" pin?))
      (flow/dispatch ::set-pin-navbar' pin?)
      pin?)))

(flow/reg-sub ::pin-navbar? pin-navbar?
              {:pin? [::pin-navbar?'] :workspace-id [:workspace.state.get/active-workspace-id]})

;; Visibility

(defn set-navbar-visible?' [db visible?] (assoc db ::visible? visible?))
(flow/reg-event ::set-navbar-visible?' set-navbar-visible?')
(flow/reg-sub ::navbar-visible?' ::visible?)

(flow/reg-sub ::last-unpinned-at (fn [db] (get db ::last-unpinned-at (js/Date. 0))))
(flow/reg-sub ::recently-unpinned?
              (fn [last-unpinned-at now] (< (.getTime now) (+ (.getTime last-unpinned-at) 250)))
              [::last-unpinned-at])

(defn pinned-navbar-visible?
  "Visibility of a pinned navbar, remembered across sessions."
  [{:keys [mini? pin? visible? ui]}]
  (cond
    mini? false
    (not pin?) false
    (some? visible?) visible?
    :else (let [stored (storage/get-edn "whNPV")
                visible? (if (some? stored) stored (get-in ui [:data :navbar-visible] true))]
            (flow/dispatch ::set-navbar-visible?' visible?)
            visible?)))

(flow/reg-sub ::pinned-navbar-visible? pinned-navbar-visible?
              {:pin? [::pin-navbar?] :mini? [:red.content-size/mini?] :visible? [::navbar-visible?']
               :ui [::workspace-user-item/active-workspace-user-item]})

(defn set-pinned-navbar-visible [db visible?]
  (storage/set-edn "whNPV" visible?)
  (let [workspace-id (flow/sub db :workspace.state.get/active-workspace-id)]
    (user-items/update-user-item-data db {:parent-id workspace-id :item-id workspace-id} assoc :navbar-visible visible?)))

(flow/reg-event ::set-pinned-navbar-visible set-pinned-navbar-visible)

(defn navbar-visible? [{:keys [mini? logged-in visible? pinned-visible? force-hide-navbar?]}]
  (cond
    mini? visible?
    logged-in (and (or visible? pinned-visible?) (not force-hide-navbar?))
    :else logged-in))

(flow/reg-sub ::navbar-visible? navbar-visible?
              {:mini? [:red.content-size/mini?] :logged-in [:app.api/logged-in?] :visible? [::navbar-visible?']
               :pinned-visible? [::pinned-navbar-visible?] :force-hide-navbar? [:navbar.api/force-hide-navbar?]})

(defn show-navbar [db]
  (cond-> (set-navbar-visible?' db true)
    (flow/sub db ::pin-navbar?) (flow/dispatch-next ::set-pinned-navbar-visible true)))

(defn hide-navbar [db]
  (cond-> (set-navbar-visible?' db false)
    (flow/sub db ::pin-navbar?) (flow/dispatch-next ::set-pinned-navbar-visible false)))

(flow/reg-event ::show-navbar show-navbar)
(flow/reg-event ::hide-navbar hide-navbar)

(defn toggle-pinned [db]
  (let [pinned? (flow/sub db ::pin-navbar?)]
    (-> (flow/dispatch-next db ::set-pin-navbar (not pinned?))
        (flow/dispatch-next (if pinned? ::hide-navbar ::show-navbar)))))

(flow/reg-event ::toggle-pinned toggle-pinned)

(flow/reg-sub ::pad-content?
              (fn [{:keys [logged-in? mini? navbar-visible? pin-navbar?]}]
                (and logged-in? (not mini?) pin-navbar? navbar-visible? (not platform/desktop-app?)))
              {:logged-in? [:app.api/logged-in?] :mini? [:red.content-size/mini?]
               :navbar-visible? [::navbar-visible?] :pin-navbar? [::pin-navbar?]})

(flow/reg-sub ::animate-navbar?
              (fn [{:keys [resizing? current-modal suppress-animation? force-hide-navbar? navbar-visible?]}]
                (and (not resizing?) (not suppress-animation?) (nil? current-modal)
                     (if platform/mobile? (not navbar-visible?) true)
                     (not force-hide-navbar?)))
              {:resizing? [::resizing?] :current-modal [:app.root.state/current-modal]
               :navbar-visible? [::navbar-visible?] :suppress-animation? [:desktop.state/suppress-animation?]
               :force-hide-navbar? [:navbar.api/force-hide-navbar?]})

(defonce navbar-toggle-hover (r/atom false))
(defonce desktop-toggle-hover (r/atom false))
(flow/reg-sub ::navbar-toggle-hover? identity navbar-toggle-hover)
(flow/reg-sub ::desktop-toggle-hover? identity desktop-toggle-hover)

;; Expanded items

(flow/reg-sub ::item-expanded?
              (fn [user-item item]
                (boolean (if (= (:item-id item) (:item-id user-item))
                           (get-in user-item [:data :expanded])
                           (get-in user-item [:data :expanded (:item-id item)]))))
              (fn [item] [::user-items/user-item {:parent-id (:parent-id item) :item-id (:item-id item)}]))

(defn set-item-expanded [db item expanded?]
  (if (:parent-id item)
    (user-items/assoc-in-user-item-data db item [:expanded] expanded?)
    (workspace-user-item/assoc-in-active-workspace-user-item-data db [:expanded (:item-id item)] expanded?)))

(flow/reg-event ::set-item-expanded set-item-expanded)

;; Width

(flow/reg-sub ::max-navbar-width
              (fn [{:keys [viewport-size mini?]}]
                (if mini? (:width viewport-size) (js/Math.round (/ (:width viewport-size) 2))))
              {:viewport-size [:red.content-size/viewport-size] :mini? [:red.content-size/mini?]})

(defn set-navbar-width [db width]
  (storage/set-edn "whNW" width)
  (let [db' (assoc db ::width width)]
    (if (::resizing? db)
      (let [max-width (flow/sub db' ::max-navbar-width)]
        (assoc db' :app.root.state/cursor (cond (<= width 200) :e-resize (>= width max-width) :w-resize :else :ew-resize)))
      db')))

(flow/reg-event ::set-navbar-width set-navbar-width)

(defn reset-navbar-width [db]
  (if-not (flow/sub db ::did-resize?)
    (-> (set-resizing db true)
        (set-navbar-width default-width)
        (flow/dispatch-delayed 100 ::set-resizing false :quiet))
    db))

(flow/reg-event ::reset-navbar-width reset-navbar-width)
(flow/reg-sub ::navbar-width' ::width)

(defn navbar-width [{:keys [navbar-width max-navbar-width]}]
  (let [width (if (number? navbar-width)
                navbar-width
                (let [stored (storage/get-edn "whNW")
                      width (if (number? stored) stored default-width)]
                  (flow/dispatch ::set-navbar-width width)
                  width))]
    (min width max-navbar-width)))

(flow/reg-sub ::navbar-width navbar-width {:navbar-width [::navbar-width'] :max-navbar-width [::max-navbar-width]})

(flow/reg-sub ::navbar-offset-x
              (fn [{:keys [navbar-visible? navbar-width inbox-visible?]}]
                (if (or navbar-visible? inbox-visible?) navbar-width 0))
              {:navbar-visible? [::navbar-visible?] :navbar-width [::navbar-width]
               :inbox-visible? [:notifications.state/active?]})

(flow/reg-sub ::shadow-visible?
              (fn [{:keys [pinned-navbar-visible? navbar-visible?]}] (and navbar-visible? (not pinned-navbar-visible?)))
              {:pinned-navbar-visible? [::pinned-navbar-visible?] :navbar-visible? [::navbar-visible?]})

(flow/reg-sub ::navbar-pinned-width
              (fn [{:keys [pinned-navbar-visible? navbar-width]}] (if pinned-navbar-visible? navbar-width 0))
              {:pinned-navbar-visible? [::pinned-navbar-visible?] :navbar-width [::navbar-width]})

(flow/reg-sub ::navbar+inbox-width
              (fn [{:keys [inbox-active? navbar-width notifications-bar-width]}]
                (+ (if inbox-active? notifications-bar-width 0) navbar-width))
              {:inbox-active? [:notifications.state/active?] :navbar-width [::navbar-pinned-width]
               :notifications-bar-width [:notifications.state/notifications-bar-width]})

(flow/reg-sub ::renaming-in-navbar?
              (fn [context] (and (some? context) (.startsWith (name context) "navbar")))
              [:items.state.rename/rename-context])

;; Original: Xxc. Workspace popups (:workspace.state.popup/workspace-popup-visible?)
;; aren't in the local app.
(flow/reg-sub ::any-navbar-popup-visible?
              (fn [menu] (boolean (let [id (:menu menu)] (and (vector? id) (= :navbar (first id))))))
              [:app.context-menu.state/menu])
