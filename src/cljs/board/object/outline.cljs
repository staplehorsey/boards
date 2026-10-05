(ns board.object.outline
  "An object's outline as a path, which connectors trim at and objects are
  tested against when they join one. Original: ADc (main.js:206634)."
  (:require ["/geom/unipath.js" :as unipath]
            [geom.paper :as paper]))

(defn outline
  "The outline of `object`: its :outline-path, else its :outline-rect, else
  its :path, else its rect. Original: ADc."
  [object]
  (let [{:keys [outline-path outline-rect path rect]} (:data object)
        ->up (fn [p] (unipath/fromPaperJSON (js/JSON.parse (paper/->json p))))]
    (cond outline-path (->up outline-path)
          outline-rect (unipath/Unipath.rectangle (clj->js outline-rect))
          path (->up path)
          :else (unipath/Unipath.rectangle (clj->js rect)))))

(defn curved?
  "Whether the outline is more than the object's rect."
  [object]
  (let [{:keys [outline-path path]} (:data object)] (boolean (or outline-path path))))

(defn overlap?
  "Whether outlines `a` and `b` cross or one lies in the other (what the
  original's kv intersects tests, Kqb)."
  [^js a ^js b]
  (boolean
   (when (and a b)
     (or (pos? (.-length (.getIntersections a b)))
         (some-> (.getPointAt a 0) (as-> p (.contains b p)))
         (some-> (.getPointAt b 0) (as-> p (.contains a p)))))))

