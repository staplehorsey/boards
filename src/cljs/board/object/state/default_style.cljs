(ns board.object.state.default-style
  "Default object styles of a board. Original: L0d/M0d (main.js:232252-232260)."
  (:require [board.object.model.default-style :as model]
            [items.state]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(defn copy-default-style-to-woc
  "Copies the board's saved default style into its working copy."
  [db {:keys [file-id]}]
  (assoc-in db [:items file-id :woc :default-style]
            (get-in (flow/sub db :items.state/item file-id) [:data :default-style])))

(flow/reg-event ::copy-default-style-to-woc copy-default-style-to-woc)

(def style-key "Original: PU." model/style-key)

(defn save-default-style
  "Saves the style of `objects` as the board's default for their kind.
  Original: P0d.
  TODO(port): only for users who can write the board (HN)."
  [db objects]
  (let [board-id (:parent-id (first objects))]
    (if (and board-id (flow/sub db :items.state/item board-id))
      (-> (ops/update-item db board-id update-in [:data :default-style] merge
                           (into {} (for [o objects] [(model/style-key o) (model/default-style-data o)])))
          (copy-default-style-to-woc {:file-id board-id}))
      db)))

(flow/reg-sub ::get-saved-default-style
              ;; Original: N0d.
              (fn [db object file-id]
                (model/saved-style (get-in db [:items file-id :woc :default-style]) object)))

(defn with-default-style
  "`object` styled like its kind's saved default, if any. Original: R0d
  (without :skip-styling?)."
  [db object]
  (if-let [saved (flow/sub db ::get-saved-default-style object (:parent-id object))]
    (model/apply-default-style object saved)
    object))
