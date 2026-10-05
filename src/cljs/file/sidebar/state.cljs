(ns file.sidebar.state
  "The file sidebar (comments, history, templates…), kept in the selected
  file's working copy. Original: file.sidebar.state (main.js:238221-238260,
  458986-459011)."
  (:require [app.state]
            [items.state.select :as select]
            [uni.flow :as flow]))

(defn- woc-path [db] [:items (select/item-id db) :woc])

(defn sidebar [db] (get-in db (conj (woc-path db) ::sidebar)))

(flow/reg-sub ::sidebar sidebar)
(flow/reg-sub ::sidebar-open? (fn [s key] (= key (:key s))) [::sidebar])
(flow/reg-sub ::sidebar-rect (fn [db] (:rect (sidebar db))))

;; The sidebar's own :min-width wins; otherwise the app's. Original: Wzd.
(flow/reg-sub ::sidebar-width
              (fn [{:keys [sidebar app-width]}] (or (get-in sidebar [:args :min-width]) app-width))
              {:sidebar [::sidebar] :app-width [:app.state/sidebar-width]})

(defn set-sidebar-rect [db rect]
  (if (sidebar db)
    (assoc-in db (conj (woc-path db) ::sidebar :rect) rect)
    db))

(defn- dispatch-event
  "Queues an event vector. Original: $t."
  [db event]
  (if event (apply flow/dispatch-next db event) db))

(defn did-close-sidebar
  "Original: Szd."
  [db]
  (if-let [after (::dispatch-after-close db)]
    (dispatch-event (dissoc db ::dispatch-after-close) after)
    db))

(defn did-open-sidebar
  "Original: Ozd."
  [db]
  (dispatch-event db (get-in (sidebar db) [:args :dispatch-after-open])))

(defn- dispatch-on-close
  "Original: Qzd."
  [db closed]
  (dispatch-event db (get-in closed [:args :dispatch-on-close])))

(defn show-sidebar
  "Opens the sidebar `key` (closing another). Args: :min-width,
  :dispatch-after-open, :dispatch-on-close. Original: Tzd."
  [db key & [args]]
  (let [previous (sidebar db)]
    (dispatch-on-close (assoc-in db (conj (woc-path db) ::sidebar) {:key key :args args}) previous)))

(defn close-sidebar
  "Original: Y5."
  [db & {:keys [dispatch-after-close]}]
  (if-let [s (sidebar db)]
    (assoc (dispatch-on-close (update-in db (woc-path db) dissoc ::sidebar) s)
           ::dispatch-after-close dispatch-after-close)
    (dispatch-event db dispatch-after-close)))

(flow/reg-event ::set-sidebar-rect set-sidebar-rect)
(flow/reg-event ::did-close-sidebar did-close-sidebar)
(flow/reg-event ::did-open-sidebar did-open-sidebar)
(flow/reg-event ::show-sidebar show-sidebar)
(flow/reg-event ::close-sidebar close-sidebar)
