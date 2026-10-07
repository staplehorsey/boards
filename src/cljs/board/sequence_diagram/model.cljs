(ns board.sequence-diagram.model
  "The geometry of a sequence diagram's actors: the box, its lifeline (the
  stem) and the activation boxes along it where connectors meet it, which
  need no rendering. Original: the :sd-actor helpers of main.js:266143-266160,
  268630-268730 and 285980-286015 (q6e, r6e, p6e, $7e, Y7e, w7e, u7e)."
  (:require [geom.rect :as rect]))

(def padding
  "Room kept around the name, inside the box. Original: B7e."
  {:left 16 :top 13 :right 16 :bottom 13})

(def default-stem-height "Original: N_f's :stem-height." 384)
(def default-width "Original: N_f's :rect." 192)

(def font-sizes
  "The name's size in px by text size. Original: u7e."
  {:xs 12 :s 14 :m 16 :l0 20 :l1 26 :l2 32})

(defn actor? [object] (= :sd-actor (get-in object [:data :object-type])))

(defn font-px "Original: u7e." [object]
  (get font-sizes (get-in object [:data :style :font-size] :m) 16))

(defn rect-of "Original: sx." [object] (get-in object [:data :rect]))

(defn stem-height "The lifeline's length from the box's top. Original: k0." [object]
  (get-in object [:data :stem-height] default-stem-height))

(defn with-stem-height "Original: o6e." [object height] (assoc-in object [:data :stem-height] height))

(defn stem-rect
  "The lifeline's box, `half` either side of its center line and 2 wide
  besides (4 with no `half`). Original: q6e."
  [object half]
  (let [r (rect-of object)
        w (+ 4 (* 2 half))]
    {:x (- (+ (:x r) (/ (:width r) 2)) (/ w 2)) :y (rect/bottom r) :width w
     :height (- (stem-height object) (:height r))}))

(defn hit-rect "The lifeline's box that is hit by the pointer. Original: r6e." [object] (stem-rect object 16))

(defn stem-end
  "The point the lifeline ends at, which the lifeline handle is at. Original: p6e."
  [object]
  (let [r (rect-of object)]
    {:x (+ (:x r) (/ (:width r) 2)) :y (+ (:y r) (stem-height object))}))

(defn full-rect "The box and its lifeline. Original: the :sd-actor wJ." [object]
  (some-> (rect-of object) (assoc :height (stem-height object))))

(defn hit?
  "Whether `pos` is on the box or near the lifeline. Original: $7e."
  [object pos]
  (boolean (or (some-> (rect-of object) (rect/contains-point? pos))
               (rect/contains-point? (hit-rect object) pos))))

(def icon-gaps
  "The space between an icon and the name by text size. Original: v7e."
  {:xs 8 :s 10 :m 12 :l0 14 :l1 16 :l2 18})

(defn icon-name "The icon beside the name, if any. Original: CJ." [object] (get-in object [:data :icon-name]))

(defn icon-size
  "The icon's size: the name's, four more for a multicolor icon. Original: u7e."
  [object]
  (+ (font-px object) (if (= :multicolor (get-in object [:data :style :icon-deco])) 4 0)))

(defn icon-gap [object] (get icon-gaps (get-in object [:data :style :font-size] :m) 12))

(defn icon-room
  "How much room an icon and its space take beside the name (0 without
  one). Original: C7e adds it to the left padding."
  [object]
  (if (icon-name object) (+ (icon-size object) (icon-gap object)) 0))

(defn text-padding
  "The padding of the name: `padding`, with the icon's room on the left.
  Original: C7e."
  [object]
  (update padding :left + (icon-room object)))

(defn min-width
  "The narrowest an actor goes. Original: the :sd-actor ux."
  [object]
  (let [{:keys [left right]} (text-padding object)]
    (+ 24 left right)))

(defn min-stem-height
  "The shortest the lifeline is: below its box and below the lowest
  connector at it (`dys`, the heights its connectors meet it at). Original:
  Y7e."
  [object dys]
  (let [base (+ 30 (:height (rect-of object)))]
    (if (seq dys) (max base (+ 12 (apply max dys))) base)))

;; ---------------------------------------------------------------------------
;; The connectors at a lifeline

(defn connector-dy
  "The height at which `connector` meets the lifeline of actor `id` (from its
  top), for each of its ends that does. Original: the dys of Y7e and x7e."
  [connector id]
  (let [{:keys [from-id to-id from-rel to-rel]} (:data connector)]
    (cond-> []
      (and (= id from-id) (some? (:dy from-rel))) (conj (:dy from-rel))
      (and (= id to-id) (some? (:dy to-rel))) (conj (:dy to-rel)))))

(defn connection-dys
  "The heights, from the top of actor `id`, at which the connectors among
  `items` meet its lifeline."
  [items id]
  (vec (for [[_ o] items
             :when (and (= :connector (get-in o [:data :object-type])) (not (:deleted o)))
             dy (connector-dy o id)]
         dy)))

(defn activation-boxes
  "The boxes drawn on the lifeline where connectors meet it (`dys`), about it
  [x y width height] at its center (`cx`), `top` its top: a box 24 tall
  about each height that the lifeline holds, joined where they come within 4
  of each other. Original: w7e, y7e."
  [dys box-height stem-h]
  (reduce (fn [boxes dy]
            (let [prev (peek boxes)]
              (if (and prev (<= (- dy 12) (+ (:y prev) (:height prev) 4)))
                (assoc-in boxes [(dec (count boxes)) :height] (+ (- dy (:y prev)) 12))
                (conj boxes {:x -3 :y (- dy 12) :width 6 :height 24}))))
          []
          (sort (distinct (filter #(and (>= % (+ box-height 12 6)) (<= % (+ (- stem-h 12) 2))) dys)))))

;; ---------------------------------------------------------------------------
;; Finding actors, for the quick-add pill

(defn- sd-actor? [o] (and (= :sd-actor (get-in o [:data :object-type])) (not (:deleted o))))

(defn center-x [actor] (let [{:keys [x width]} (rect-of actor)] (+ x (/ width 2))))

(defn on-lifeline?
  "Whether height `y` is on the lifeline of `actor`, clear of its ends.
  Original: L7e."
  [y actor]
  (let [r (rect-of actor)]
    (<= (+ (rect/bottom r) 6 12) y (- (+ (:y r) (stem-height actor)) 12 1))))

(defn nearest-actor
  "The nearest actor to the `dir` (:left or :right) of `actor` within 800px
  whose lifeline is at height `y`; nil when none. Original: N7e."
  [children actor dir y]
  (let [w (:width (rect-of actor))
        {:keys [x] :as r} (full-rect actor)
        region (cond-> (assoc r :width 800) (= :left dir) (assoc :x (- x (- 800 w))))
        cx (center-x actor)]
    (->> (vals children)
         (filter sd-actor?)
         (remove #(= (:item-id %) (:item-id actor)))
         (filter #(on-lifeline? y %))
         (filter #(rect/intersects? region (full-rect %)))
         (filter #(case dir :left (< (center-x %) cx) :right (> (center-x %) cx)))
         (sort-by #(js/Math.abs (- (center-x %) cx)))
         first)))

(defn- end-dy
  "The height below the actor's top that connector `c` meets `actor` at."
  [c actor-id]
  (let [{:keys [from-id to-id from-rel to-rel]} (:data c)]
    (cond (= from-id actor-id) (:dy from-rel) (= to-id actor-id) (:dy to-rel))))

(defn nearest-connector
  "The first connector at `actor` (from the top) that is at or above height
  `y`, else the last, whose style a new one copies. Original: P7e."
  [children actor y]
  (let [top (:y (rect-of actor))
        id (:item-id actor)
        at (->> (vals children)
                (filter #(and (= :connector (get-in % [:data :object-type])) (not (:deleted %))))
                (keep (fn [c] (when-let [dy (end-dy c id)] [dy c])))
                (sort-by first))]
    (some-> (or (first (filter #(<= (+ top (first %)) y) at)) (last at)) second)))

(defn connected
  "The actors joined to `actor` by connectors, directly or through others,
  with it. Original: Q7e."
  [children actor-id]
  (loop [todo [actor-id] seen #{}]
    (if (empty? todo)
      (keep children seen)
      (let [id (peek todo) todo (pop todo)]
        (if (seen id)
          (recur todo seen)
          (recur (into todo (for [c (vals children)
                                  :when (and (= :connector (get-in c [:data :object-type])) (not (:deleted c)))
                                  :let [{:keys [from-id to-id]} (:data c)]
                                  other (cond (= from-id id) [to-id] (= to-id id) [from-id])
                                  :when (and other (contains? children other))]
                              other))
                 (conj seen id)))))))


(def actor-gap "How far an actor added beside another sits from it. Original: J7e." 96)

(defn beside-rect
  "The rect of an actor added to the `dir` (:left or :right) of `actor`."
  [actor dir]
  (let [{:keys [x width] :as r} (rect-of actor)]
    (assoc r :x (if (= :left dir) (- x actor-gap width) (+ x width actor-gap)))))
