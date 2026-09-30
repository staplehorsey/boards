(ns board.guides.model
  "Snapping moved objects to other objects' edges and centers, else to the
  grid. Original: board.guides.model (main.js:214990-215140, 430395-430410)."
  (:require [geom.rect :as rect]))

(def snap-distance
  "Original: snap-mode-dist (o2c), 12 in every toolbar mode."
  12)

(defn object-snap-points
  "The vertical (:x) and horizontal (:y) lines of `r` that others snap to.
  Original: Gxb."
  [r]
  [{:x (js/Math.round (rect/left r)) :rect r}
   {:x (js/Math.round (+ (:x r) (/ (:width r) 2))) :rect r :center? true}
   {:x (js/Math.round (rect/right r)) :rect r}
   {:y (js/Math.round (rect/top r)) :rect r}
   {:y (js/Math.round (+ (:y r) (/ (:height r) 2))) :rect r :center? true}
   {:y (js/Math.round (rect/bottom r)) :rect r}])

(defn round-to-grid
  "Original: lK."
  [v grid]
  (let [lo (- v (mod v grid))
        hi (+ lo grid)]
    (if (< (- v lo) (- hi v)) lo hi)))

(defn- snap-point
  "Snaps point `p` to the first snap point within `dist` on each axis.
  Original: K3c."
  [p dist points]
  (reduce (fn [{:keys [snapped-x? snapped-y?] :as p} sp]
            (let [x? (and (:x sp) (not snapped-x?) (< (js/Math.abs (- (:x sp) (:x p))) dist))
                  y? (and (:y sp) (not snapped-y?) (< (js/Math.abs (- (:y sp) (:y p))) dist))]
              (cond-> p
                x? (assoc :x (:x sp) :snapped-x? true)
                y? (assoc :y (:y sp) :snapped-y? true))))
          p points))

(defn- best-adjustment
  "The smallest snap adjustment on `axis` among the candidates. Original: Q3c."
  [candidates axis]
  (reduce (fn [best {:keys [original snapped]}]
            (if (get snapped (if (= :x axis) :snapped-x? :snapped-y?))
              (let [d (- (get snapped axis) (get original axis))]
                (if (or (nil? best) (< (js/Math.abs d) (js/Math.abs best))) d best))
              best))
          nil candidates))

(defn snap-rect
  "Moves rect `r` so its top-left, bottom-right or center lines up with a snap
  point within `dist`; an axis that doesn't line up snaps to `grid-size`.
  Edges snap to edges and centers to centers. Original: R3c."
  [r dist points grid-size]
  (let [centers (filter :center? points)
        edges (remove :center? points)
        round-point (fn [p] (-> p (update :x js/Math.round) (update :y js/Math.round)))
        candidates (for [[p center?] [[{:x (rect/left r) :y (rect/top r)} false]
                                      [{:x (rect/right r) :y (rect/bottom r)} false]
                                      [(rect/center r) true]]
                         :let [p (round-point p)]]
                     {:original p :snapped (snap-point p dist (if center? centers edges))})
        dx (best-adjustment candidates :x)
        dy (best-adjustment candidates :y)]
    (cond-> r
      dx (update :x #(js/Math.round (+ % dx)))
      (and (not dx) grid-size) (update :x round-to-grid grid-size)
      dy (update :y #(js/Math.round (+ % dy)))
      (and (not dy) grid-size) (update :y round-to-grid grid-size))))
