(ns editor.toggle.state
  "Collapsing the toggle list items of a doc. Original: editor.toggle.state
  (toggle-block-id, track)."
  (:require [editor.core.views.input :as input]
            [page.search.state :as search]
            [uni.flow :as flow]))

(defn track
  "The toggle is tracked as a user event. Original: track (no server here)."
  [db & _]
  db)

(flow/reg-event ::track track)

(defn toggle-block-id
  "Collapses or expands toggle block `block-id` of doc `page-id`. Original:
  toggle-block-id."
  [db page-id block-id]
  (let [opened? (contains? (flow/sub db ::search/expanded) block-id)]
    (-> (if opened?
          ;; It shows open only for the search: the click closes it.
          (search/toggled db block-id)
          (input/toggle-collapsed db page-id block-id))
        (flow/call-event ::track :toggle-block))))

(flow/reg-event ::toggle-block-id toggle-block-id)
