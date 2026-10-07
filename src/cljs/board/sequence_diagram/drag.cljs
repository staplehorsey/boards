(ns board.sequence-diagram.drag
  "Where a dragged part of a sequence diagram goes: the pure parts of the
  pointer interactions with participants and events. Original: WEh, XEh,
  YEh, aFh, dFh (target of a drag), iFh and hFh (where the dragged part is
  drawn) and RCh, PGh (the event ends); main.js:332244-332530,
  332560-332650, 331283-331300, 333252-333267."
  (:require [board.sequence-diagram.diagram :as diagram]))

(def move-threshold
  "How far the pointer moves before a press on a part is a drag. Original: pCh's gZa(q, B, 4)."
  4)

(defn clamp [v lo hi] (max lo (min hi v)))

(defn center-x [{:keys [x width]}] (+ x (/ width 2)))
(defn center-y [{:keys [y height]}] (+ y (/ height 2)))

(defn nearest-index
  "The index among `centers` (ascending) that `v` falls to: the first one
  whose midpoint with the next lies beyond it, else the last. Original: WEh."
  [v centers]
  (let [n (count centers)]
    (if (<= n 1)
      0
      (clamp (loop [i 0]
               (cond (>= i n) (dec n)
                     (< i (dec n)) (if (< v (/ (+ (nth centers i) (nth centers (inc i))) 2)) i (recur (inc i)))
                     :else i))
             0 (dec n)))))

(defn participant-index
  "Where a participant dragged to `x` (relative to the diagram) goes among
  the participants (`positions` is the diagram's, the participants `ps`).
  Original: XEh."
  [x ps positions]
  (nearest-index x (mapv #(center-x (get-in positions [(:identifier %) :rect])) ps)))

(defn event-index
  "Where an event dragged to height `y` goes among the events `es`. Original: YEh."
  [y es positions]
  (nearest-index y (mapv #(center-y (get-in positions [(:identifier %) :rect])) es)))

(defn event-ends
  "The ends event `e` dragged sideways to `x` takes: both ends moved so that
  it spans as many participants as it did, the nearest to `x` of the places
  it can be. {:from id :to id}; nil when its ends aren't known. Original: aFh."
  [x ps positions e]
  (let [ids (mapv :identifier ps)
        a (.indexOf ids (:from e))
        b (.indexOf ids (:to e))]
    (when (and (>= a 0) (>= b 0))
      (let [span (- b a)
            n (count ids)
            centers (mapv #(center-x (get-in positions [% :rect])) ids)
            places (for [i (range n) :let [j (+ i span)] :when (and (>= j 0) (< j n))] [i j])
            [i j] (first (sort-by (fn [[i j]] (js/Math.abs (- x (/ (+ (nth centers i) (nth centers j)) 2)))) places))]
        (when i {:from (nth ids i) :to (nth ids j)})))))

(defn nearest-participant
  "The participant whose center is nearest `x`, among `ps`. Original: dFh."
  [x ps positions]
  (:identifier (first (sort-by #(js/Math.abs (- x (center-x (get-in positions [(:identifier %) :rect])))) ps))))

;; ---------------------------------------------------------------------------
;; The ends of an event, which can be dragged to another participant

(defn end-point
  "Where end `which` (:from or :to) of event `e` is, relative to the diagram:
  at the middle of its participant, at the height of the event (a message to
  oneself leaves and comes back, its second end below the first by its
  height). Original: PGh."
  [positions e which]
  (let [from (get-in positions [(:from e) :rect])
        to (get-in positions [(:to e) :rect])
        dy (or (get-in positions [(:identifier e) :dy]) 0)
        loop? (= (:from e) (:to e))
        x (center-x from)
        y (+ (:y from) dy)]
    (case which
      :from {:x x :y y}
      :to {:x (if loop? x (center-x to))
           :y (if loop? (+ y (:height (get-in positions [(:identifier e) :rect] {:height 0}))) y)})))

(defn end-at
  "The end of event `e` (:from or :to) within 15px of `pos` (relative to the
  diagram), the nearer when both are, the second when equal; nil when none.
  Original: RCh."
  [positions e pos]
  (let [dist (fn [p] (js/Math.hypot (- (:x pos) (:x p)) (- (:y pos) (:y p))))
        a (dist (end-point positions e :from))
        b (dist (end-point positions e :to))]
    (cond (and (<= b 15) (<= b a)) :to
          (<= a 15) :from
          (<= b 15) :to)))

(defn event-at-end
  "{:event-id :which} of the event of `es` with an end within 15px of `pos`,
  the last drawn first. Original: RCh."
  [positions es pos]
  (some (fn [e] (when-let [which (end-at positions e pos)] {:event-id (:identifier e) :which which}))
        (reverse es)))

;; ---------------------------------------------------------------------------
;; Where the dragged part is drawn

(defn participant-center
  "The center the dragged participant is drawn at: where the pointer is,
  but between the first and last participants'. Original: iFh."
  [x centers]
  (clamp x (apply min centers) (apply max centers)))

(defn event-dy
  "How far below its participants' tops the dragged event is drawn: where it
  was, moved as the pointer has moved (`delta`), but no higher than the
  first event and no lower than the lifelines allow. Original: iFh."
  [orig-dy delta lo hi]
  (clamp (+ orig-dy delta) lo (max lo hi)))

(defn after-drag
  "`object` as it will be once the drag `d` ({:type :participant|:event, :id,
  :index, :ends}) is dropped. Original: vDh, cFh (xDh, nDh, zDh)."
  [object {:keys [type id index ends]}]
  (case type
    :end (cond-> object ends (diagram/set-event-endpoints id (:from ends) (:to ends)))
    :participant (cond-> object (some? index) (diagram/move-participant id index))
    :event (cond-> object
             (some? index) (diagram/move-event id index)
             ends (diagram/set-event-endpoints id (:from ends) (:to ends)))
    object))
