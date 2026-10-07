(ns board.object.outline
  "An object's outline as a path, which connectors trim at and objects are
  tested against when they join one. Original: ADc (main.js:206634)."
  (:require ["/geom/unipath.js" :as unipath]
            [geom.paper :as paper]))

(defn outline
  "The outline of `object`: its :outline-path, else its :outline-rect, else
  its :path, else its rect. With :scale, shrunk about its center by that
  factor. Original: ADc (and a path's scale)."
  [object & {:keys [scale]}]
  (let [{:keys [outline-path outline-rect path rect]} (:data object)
        about (fn [{:keys [x y width height]}] [(+ x (/ width 2)) (+ y (/ height 2))])
        ->up (fn [p]
               (let [[cx cy] (about rect)
                     p (if scale (paper/scale p scale scale cx cy) p)]
                 (unipath/fromPaperJSON (js/JSON.parse (paper/->json p)))))
        scaled-rect (fn [r]
                      (let [[cx cy] (about r) w (* scale (:width r)) h (* scale (:height r))]
                        {:x (- cx (/ w 2)) :y (- cy (/ h 2)) :width w :height h}))
        rect* (fn [r] (unipath/Unipath.rectangle (clj->js (if scale (scaled-rect r) r))))]
    (cond outline-path (->up outline-path)
          outline-rect (rect* outline-rect)
          path (->up path)
          :else (rect* rect))))

(defn crosses?
  "Whether outlines `a` and `b` cross or touch each other (Kqb: paths that
  intersect, not one inside the other)."
  [^js a ^js b]
  (boolean (and a b (.intersects a b))))

(defn center-line
  "The outline of the straight line between the centers of `a` and `b`, rects."
  [a b]
  (let [mid (fn [{:keys [x y width height]}] #js {:x (+ x (/ width 2)) :y (+ y (/ height 2))})]
    (unipath/Unipath.line (mid a) (mid b))))

(defn curved?
  "Whether the outline is more than the object's rect."
  [object]
  (let [{:keys [outline-path path]} (:data object)] (boolean (or outline-path path))))
