(ns board.canvas.facets.present
  "While presenting a fill slide, paints the slide color behind the board."
  (:require ["/red/canvas/index.js" :as unicanvas]
            [board.canvas.facet :as facet]
            [board.present.state :as present]
            [uni.flow :refer [<sub]]))

(defn add [instance]
  (let [vk (facet/viewport-key instance)
        ^js uc (facet/uc instance)
        ^js layer (unicanvas/createFillLayer uc "#F0F4F7")
        f (assoc (facet/facet :present) :bg-layer layer)]
    (facet/track! f :background-color
                  (fn []
                    (if-let [color (<sub ::present/background-color vk)]
                      (do (.setColor layer color) (.setHidden layer false))
                      (.setHidden layer true))))
    (facet/add-facet instance f)))
