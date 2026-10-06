(ns board.canvas.facets.movement
  "Draws what moving objects show above the board (the movement overlays):
  a dragged mind map node as a card with its line to the new parent.
  Original: WOf with the per-type overlay UOf (main.js:238640-238675)."
  (:require [board.canvas.draw :as draw]
            [board.canvas.facet :as facet]
            [board.mindmap.state.move]
            [board.multiplayer.moves]
            [board.object.state.moving :as moving]
            [reagent.core :as r]
            [uni.flow :refer [<sub]]))

(defn add
  "Keeps one sprite per movement overlay, above every object."
  [instance]
  (let [^js sprite-layer (:sprite-layer instance)
        f (facet/facet :movement)
        dirty (r/atom 0)
        drawn (atom #{})]
    (facet/track! f :movement
                  (fn []
                    @dirty
                    (let [overlays (concat (<sub ::moving/movement-overlays)
                                           (<sub :board.multiplayer.moves/movement-overlays))
                          ids (set (map (fn [[id _]] (str id "-m")) overlays))]
                      (doseq [id (remove ids @drawn)] (.removeSprite sprite-layer id))
                      (reset! drawn ids)
                      (doseq [[id overlay] overlays]
                        (let [rect (draw/movement-overlay-rect overlay)]
                          (.addOrReplaceSprite sprite-layer
                                               #js {:id (str id "-m")
                                                    :rect (clj->js rect)
                                                    :zIndex #js [2147483647]
                                                    :ignoreParentClip true
                                                    :draw (fn [ctx]
                                                            (draw/draw-movement-overlay ctx overlay rect
                                                                                        {:on-load #(swap! dirty inc)}))}))))))
    (facet/add-facet instance f)))
