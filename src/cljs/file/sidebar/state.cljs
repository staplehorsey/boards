(ns file.sidebar.state
  "The file sidebar (comments, history, templates…), kept in the selected
  file's working copy. Original: file.sidebar.state (main.js:238221-238260,
  458986-459011)."
  (:require [items.state.select :as select]
            [uni.flow :as flow]))

(defn- woc-path [db] [:items (select/item-id db) :woc])

(defn sidebar [db] (get-in db (conj (woc-path db) ::sidebar)))

(flow/reg-sub ::sidebar sidebar)
(flow/reg-sub ::sidebar-open? (fn [s key] (= key (:key s))) [::sidebar])
(flow/reg-sub ::sidebar-rect (fn [db] (:rect (sidebar db))))

;; TODO(port): the user's saved sidebar width (:app.state/sidebar-width).
(def default-width 360)
(flow/reg-sub ::sidebar-width
              (fn [s] (max (or (get-in s [:args :min-width]) 0) default-width))
              [::sidebar])

(defn set-sidebar-rect [db rect]
  (if (sidebar db)
    (assoc-in db (conj (woc-path db) ::sidebar :rect) rect)
    db))

(defn did-close-sidebar [db]
  (if-let [after (::dispatch-after-close db)]
    (-> (dissoc db ::dispatch-after-close) (flow/dispatch-next (first after) (rest after)))
    db))

(flow/reg-event ::set-sidebar-rect set-sidebar-rect)
(flow/reg-event ::did-close-sidebar did-close-sidebar)
;; TODO(port): did-open-sidebar, show-sidebar, close-sidebar and the sidebar contents.
