(ns board.sequence-diagram.layout
  "Where a sequence diagram's participants and events go: the participants
  side by side, far enough apart for the labels of the events between them,
  the events down the page in order, and every lifeline as long as the
  diagram is tall. Positions are relative to the diagram's origin (the left
  of the first participant, the top of the participants). Original: P8e with
  Q3f (participants), R3f (events), S3f (lifelines) and t7e (event rects)
  (main.js:268631-268860, 269209)."
  (:require [board.sequence-diagram.diagram :as diagram]
            [geom.rect :as rect]))

(def participant-gap "The least space between two participants' boxes. Original: Q3f." 64)
(def label-room "What a label needs beyond its text between participants. Original: Q3f." 96)
(def event-gap "The space between events, and under the participants. Original: R3f." 48)
(def lifeline-end "How far a lifeline reaches below the last event. Original: S3f." 12)
(def event-padding "Room above and below an event's line, in all (a label's padding). Original: p7e." 16)

(defn- center-x [{:keys [x width]}] (+ x (/ width 2)))

(defn- tall
  "What an event takes up below its line when it loops back: its text and
  room. Original: e6e."
  [h]
  (+ (or h 0) event-gap))

(defn event-rect
  "The rect of an event between participants whose boxes are `from-rect` and
  `to-rect` (`loop?` when they are the same), its line `dy` below their top,
  with its label's `text-rect` (or nil); `line-height` is the line height of
  its text size. Original: t7e. Returns {:rect :ev-height :half-h :arrow-y}."
  [from-rect to-rect loop? dy text-rect line-height]
  (let [text-h (:height text-rect)
        text-w (:width text-rect)
        from-x (center-x from-rect)
        to-x (if loop? (rect/right from-rect) (center-x to-rect))
        y (+ (:y from-rect) dy)
        lo (min from-x to-x)
        hi (max from-x to-x)
        height (max (+ line-height event-padding) (or text-h 0))
        half (/ height 2)
        mid (if loop? to-x (/ (+ from-x to-x) 2))
        r (if loop?
            {:x from-x :y y :width (- to-x from-x) :height (tall text-h)}
            {:x (- lo 4) :y (- y half) :width (+ (- hi lo) 8) :height height})
        r (if text-w
            (let [left (min (:x r) (- mid (/ text-w 2)))
                  right (max (rect/right r) (+ mid (/ text-w 2)))]
              (assoc r :x left :width (- right left)))
            r)]
    {:rect r :ev-height height :half-h half :arrow-y y}))

(defn lay-out
  "The layout of `object` (a sequence diagram), given the size each part
  takes alone: `sizes` is {:participants {id {:width :height}} :events {id
  text-rect-or-nil}} and `line-height` that of the events' text size.
  Returns {:participants {id {:rect :stem-height}}, :events {id {:dy :to-dy
  :rect :loop?}}, :rect}, :rect being what they take up."
  [object {:keys [participants events line-height] :or {line-height 24}}]
  (let [ps (diagram/participants object)
        es (diagram/events object)
        ;; Along: each box a gap from the one before, wider where an event's
        ;; label needs it (Q3f).
        boxes (loop [[p & more] ps, x 0, out {}]
                (if-not p
                  out
                  (let [{w :width h :height} (get participants (:identifier p))
                        out (assoc out (:identifier p) {:x x :y 0 :width w :height h})]
                    (if-let [n (first more)]
                      (let [nw (:width (get participants (:identifier n)))
                            between (filter #(or (and (= (:identifier p) (:from %)) (= (:identifier n) (:to %)))
                                                 (and (= (:identifier n) (:from %)) (= (:identifier p) (:to %))))
                                            es)
                            needed (if (seq between)
                                     (apply max (map #(+ (or (:width (get events (:identifier %))) 0) label-room) between))
                                     0)
                            between-centers (max (+ participant-gap (/ w 2) (/ nw 2)) needed)]
                        (recur more (- (+ x (/ w 2) between-centers) (/ nw 2)) out))
                      out))))
        ;; Down: the events, an arrow through the middle of each label (R3f).
        top (+ (reduce max 0 (map :height (vals boxes))) event-gap)
        {placed :events end :y}
        (reduce (fn [{:keys [y] :as acc} e]
                  (let [th (:height (get events (:identifier e)))
                        loop? (= (:from e) (:to e))
                        dy (if loop? y (+ y (/ (or th 0) 2)))
                        to-dy (+ dy (if loop? (tall th) 0))
                        next-y (if loop? (+ y (tall th) event-gap) (+ dy (/ (or th 0) 2) event-gap))]
                    (-> acc
                        (assoc-in [:events (:identifier e)] {:dy dy :to-dy to-dy :loop? loop?})
                        (assoc :y next-y))))
                {:events {} :y top} es)
        stem (+ end lifeline-end)
        parts (into {} (map (fn [[id box]] [id {:rect box :stem-height stem}])) boxes)
        placed (into {}
                     (map (fn [e]
                            (let [id (:identifier e)
                                  {:keys [dy loop?] :as m} (get placed id)
                                  placed-rect (:rect (event-rect (get boxes (:from e)) (get boxes (:to e)) loop? dy
                                                                 (get events id) line-height))]
                              [id (assoc m :rect placed-rect)])))
                     es)]
    {:participants parts
     :events placed
     :rect (rect/bounding-rect (concat (map (fn [[_ {box :rect stem-height :stem-height}]] (assoc box :height stem-height)) parts)
                                       (map (comp :rect val) placed)))}))
