(ns board.object.state.moving
  "Which objects are moving: the state of a move, which
  board.object.state.move starts, updates and ends. Original:
  board.object.state.moving (main.js:213005-213100, 444841-444920)."
  (:require [board.object.model :refer [object-type]]
            [board.object.model.move :as move-model]
            [board.pointer.state.busy]
            [items.state]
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
(declare object-delta)

(def fast-move-threshold
  "More moving objects than this move as sprites only (f5c: the render
  copies are not rewritten on every pointer move)."
  100)

(flow/reg-sub ::fast-move-only
              ;; The move, when it is a fast one (only sprites move).
              (fn [m] (when (:fast? m) m))
              [::fast-move])
(flow/reg-sub ::fast-move-file-id (fn [m] (:file-id m)) [::fast-move-only])

(flow/reg-sub ::movement-delta
              ;; How far a fast move draws object `id` moved, by its sprite alone. Original: the
              ;; fast-move :movements.
              ;; Every object's sprite reads this: its inputs are the fast move alone, so a
              ;; slow move (a few objects, whose render copies move) or any other change of
              ;; the db doesn't run it again for every object of the board.
              (fn [{:keys [m items]} id]
                (when (and m (contains? (:all-ids m) id))
                  (when-let [o (get items id)]
                    (object-delta o m))))
              (fn [_id]
                {:m [::fast-move-only]
                 :items [:uni.flow/when-sub [::fast-move-only] [:items.state/parent-children [::fast-move-file-id]]]}))

(flow/reg-sub ::moving-object-id? (fn [db id] (contains? (:all-ids (fast-move db)) id)))
(flow/reg-sub ::move-delta (fn [db] (:delta (fast-move db))))

(flow/reg-sub ::moving-objects-bounds
              ;; Original: bYc.
              (fn [db]
                (when-let [{:keys [start-bounds delta]} (fast-move db)]
                  (assoc start-bounds :x (+ (:x start-bounds) (:x delta)) :y (+ (:y start-bounds) (:y delta))))))

(defn reset-fast-move
  "Original: wYc. A fast move's movement deltas end with the move (clear-fast-move)."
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

(defmulti on-movement-started
  "Called for each moving object (as saved) when a move starts, with the
  move `m`: [m db]. Original: on-movement-started (OXc)."
  (fn [_m object _db] (object-type object)))
(defmethod on-movement-started :default [m _ db] [m db])

(defmulti on-movement-updated
  "Called for each moving object (as saved) whenever the move's :delta
  changes: [m db]. Original: on-movement-updated (TXc)."
  (fn [_m object _db] (object-type object)))
(defmethod on-movement-updated :default [m _ db] [m db])

(defmulti object-delta
  "How far moving `object` is drawn moved, nil to leave it where it was.
  Original: get-object-delta (rYc, pYc)."
  (fn [object _m] (object-type object)))
(defmethod object-delta :default [_ m] (:delta m))

(defmulti moving-object
  "How moving `object` (as it started) draws during move `m`: moved by its
  delta. Original: the moving sprites (get-object-delta rYc; a type may draw
  something else instead, UOf)."
  (fn [object _m] (object-type object)))
(defmethod moving-object :default [object m]
  (if-let [d (object-delta object m)] (move-model/translate-object object d) object))

(defmulti movement-overlay
  "What a moving `object` draws above the board while move `m` runs (nil:
  nothing), for the movement overlays layer. `db` is the app db. Original:
  the movement overlay method UOf (listed by WOf)."
  (fn [object _m _db] (object-type object)))
(defmethod movement-overlay :default [_ _ _] nil)

(flow/reg-sub ::movement-overlays
              ;; [[id overlay]] of the moving objects that have one. Original: hYc, WOf.
              (fn [db]
                (when-let [m (fast-move db)]
                  (into [] (keep (fn [id]
                                   (when-let [o (get-in db [:items (:file-id m) :woc :items id])]
                                     (when-let [overlay (movement-overlay o m db)] [id overlay]))))
                        (:all-ids m)))))

(defn apply-to-moving
  "Runs `f` (one of the multimethods above) for each of the move's objects
  as saved: [m db]. Original: MXc."
  [m db f]
  (reduce (fn [[m db] id]
            (if-let [o (get-in db [:items (:file-id m) :woc :items id])]
              (f m o db)
              [m db]))
          [m db] (:all-ids m)))
