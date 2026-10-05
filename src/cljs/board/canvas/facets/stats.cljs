(ns board.canvas.facets.stats
  "The renderer's performance stats panel, when the user turned it on.
  Original: LYh."
  (:require [board.canvas.facet :as facet]
            [board.canvas.state :as state]
            [uni.flow :refer [<sub]]))

(defn add [instance]
  (let [^js uc (facet/uc instance)
        f (facet/facet :stats)]
    (facet/track! f :stats
                  (fn []
                    (set! (.-statsUIConfig uc)
                          (clj->js (if (<sub ::state/show-stats?)
                                     {:fps true :compositeTime true :redrawTime true :memory true :tileMemory true}
                                     {})))))
    (facet/add-facet instance f)))
