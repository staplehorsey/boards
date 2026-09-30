(ns app.root.state
  "Which top-level view the app shows (e.g. the pane layout) and its args."
  (:require [red.hooks :as hooks]
            [uni.flow :as flow]))

(defn root-view-id [db] (:root-view-id db))
(flow/reg-sub ::root-view-id root-view-id)

(defn set-cursor
  "Forces a page-wide cursor (e.g. while resizing), or clears it with nil."
  [db cursor]
  (if cursor (assoc db ::cursor cursor) (dissoc db ::cursor)))

(flow/reg-sub ::cursor ::cursor)

;; Open modals, as a stack.
(flow/reg-sub ::modal-root (fn [db] (get-in db [::modals])))
(flow/reg-sub ::current-modal peek [::modal-root])
(flow/reg-sub ::modal-view-id :id [::current-modal])

(defn set-root-view-id
  "Switches the root view. Modules react through the ::root-view-change hook
  (called with the previous and new view ids)."
  [db view-id & args]
  (let [previous (flow/sub db ::root-view-id)
        db (assoc db :root-view-id view-id :root-view-args args)]
    (if (not= previous view-id)
      (hooks/apply-hooks db ::root-view-change previous view-id)
      db)))

(flow/reg-event ::set-root-view-id set-root-view-id)
