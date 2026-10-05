(ns board.object.state.default-style
  "Default object styles of a board. Original: L0d/M0d (main.js:232252-232260)."
  (:require [board.object.model.default-style :as model]
            [items.state]
            [items.state.access :as access]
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
  Saved only where the board's parent is writable. Original: P0d."
  [db objects]
  (let [board-id (:parent-id (first objects))
        parent-id (:parent-id (flow/sub db :items.state/item board-id))
        writable? (some-> (flow/sub db :items.state/item parent-id) access/readwrite?)]
    (-> (if writable?
          (ops/update-item db board-id update-in [:data :default-style] merge
                           (into {} (for [o objects
                                         :let [data (model/default-style-data o)]
                                         :when (some? data)]
                                     [(model/style-key o) data])))
          db)
        (copy-default-style-to-woc {:file-id board-id}))))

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
