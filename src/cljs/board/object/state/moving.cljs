(ns board.object.state.moving
  "Which objects are moving. Original: board.object.state.moving
  (main.js:213005-213060, 444841-444920)."
  (:require [board.object.state.move :as move]
            [uni.flow :as flow]))

(flow/reg-sub ::moving-object-ids (fn [ids _] ids) [::move/moving-object-ids])
(flow/reg-sub ::moving-objects? (fn [m _] m) [::move/moving-objects?])
(flow/reg-sub ::moving-locally? (fn [m _] m) [::move/moving-objects?])
(flow/reg-sub ::moving-object-id? (fn [ids id] (contains? ids id)) [::move/moving-object-ids])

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
