(ns board.canvas.facets.image
  "Caches the images objects draw in the renderer before they are drawn, and
  frees them when released. Original: the :image facet (EYh, FYh)."
  (:require [board.canvas.facet :as facet]
            [red.canvas.draw :as draw]))

(defn add [instance]
  (let [^js uc (facet/uc instance)
        k (gensym "image-facet")
        f (assoc (facet/facet :image) :key k)]
    (swap! draw/load-handlers assoc k (fn [url success?] (when success? (.cacheImage uc url))))
    (swap! draw/release-handlers assoc k (fn [url] (.releaseImage uc url)))
    (facet/add-facet instance f)))

(defmethod facet/dispose-facet-type! :image [f _instance]
  (swap! draw/load-handlers dissoc (:key f))
  (swap! draw/release-handlers dissoc (:key f)))
