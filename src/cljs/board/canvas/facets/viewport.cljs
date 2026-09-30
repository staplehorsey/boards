(ns board.canvas.facets.viewport
  "Keeps the renderer's scale and offset in step with the viewport state."
  (:require [board.canvas.facet :as facet]
            [board.viewport-data.state :as viewport-data]
            [uni.flow :refer [<sub]]))

(defn add [instance]
  (let [vk (facet/viewport-key instance)
        ^js uc (facet/uc instance)
        f (facet/facet :viewport)]
    (facet/track! f :viewport-data
                  (fn []
                    (let [data (<sub ::viewport-data/viewport-data vk)
                          zoom (or (:zoom data) 1)
                          {:keys [x y]} (or (:stage-offset data) {:x 0 :y 0})]
                      (.setViewportScaleOffset uc (/ 1 zoom) #js {:x (- x) :y (- y)} #js {:sync true}))))
    (facet/add-facet instance f)))
