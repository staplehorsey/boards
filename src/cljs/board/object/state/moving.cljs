(ns board.object.state.moving
  "Which objects are moving: the state of a move, which
  board.object.state.move starts, updates and ends. Original:
  board.object.state.moving (main.js:213005-213100, 444841-444920)."
  (:require [board.pointer.state.busy]
            [uni.flow :as flow]))

(defn fast-move
  "The move in progress: {:file-id :all-ids :selected-ids :start-objects
  :start-bounds :start-pos :pos-offset :delta}. Original: YXc."
  [db]
  (::fast-move db))

(defn set-fast-move [db m] (assoc db ::fast-move m))
(defn clear-fast-move [db] (dissoc db ::fast-move))

(flow/reg-sub ::fast-move fast-move)
(flow/reg-sub ::all-moving-object-ids (fn [db] (:all-ids (fast-move db))))
(flow/reg-sub ::moving-objects? (fn [db] (boolean (seq (:all-ids (fast-move db))))))
(flow/reg-sub ::moving-locally? (fn [db] (boolean (seq (:all-ids (fast-move db))))))
(flow/reg-sub ::moving-object-id? (fn [db id] (contains? (:all-ids (fast-move db)) id)))
(flow/reg-sub ::move-delta (fn [db] (:delta (fast-move db))))

(flow/reg-sub ::moving-objects-bounds
              ;; Original: bYc.
              (fn [db]
                (when-let [{:keys [start-bounds delta]} (fast-move db)]
                  (assoc start-bounds :x (+ (:x start-bounds) (:x delta)) :y (+ (:y start-bounds) (:y delta))))))

(defn reset-fast-move
  "Original: wYc.
  TODO(port): the fast-move movement records (sprite-only moves of many
  objects, :movements) it clears are not ported; moves update the render copy."
  [db]
  db)

(flow/reg-event ::reset-fast-move reset-fast-move)

(defn set-moving-object-ids
  "Original: EXc."
  [db ids]
  (assoc db ::moving-object-ids-set (set ids)))

(defn unset-moving-object-ids
  "Original: FXc."
  [db & _]
  (dissoc db ::moving-object-ids-set))

(flow/reg-event ::set-moving-object-ids set-moving-object-ids)
;; Objects moved by the keyboard, flagged for a moment after the nudge (the
;; pointer counts as busy meanwhile).
(flow/reg-sub ::keyboard-moving? (fn [db _] (boolean (seq (::moving-object-ids-set db)))))
(flow/reg-event ::unset-moving-object-ids unset-moving-object-ids)

;; Moving by pointer or keyboard keeps the pointer busy (CM).
(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::moving
                          [:uni.flow/or-sub [::moving-objects?] [::keyboard-moving?]])
