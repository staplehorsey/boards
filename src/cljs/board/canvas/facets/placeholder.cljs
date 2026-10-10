(ns board.canvas.facets.placeholder
  "Draws the placement tool's placeholder object above every other object.
  Original: GYh (main.js:341676-341695)."
  (:require [board.canvas.draw :as draw]
            [board.canvas.facet :as facet]
            [board.canvas.facets.objects :as objects]
            [board.history.state]
            [board.placeholder.state]
            [reagent.core :as r]
            [uni.flow :refer [<sub]]))

(defn add
  "Original: GYh."
  [instance]
  (let [vk (facet/viewport-key instance)
        sprite-layer (:sprite-layer instance)
        f (facet/facet :placeholder)
        dirty (r/atom 0)
        drawn (atom nil)]
    (facet/track! f :placeholder
                  (fn []
                    @dirty
                    ;; In history mode the board's own layer, the placeholder's, is hidden (yYh).
                    (let [object (when-not (<sub :board.history.state/hide-live-objects? (:pane-id vk))
                                   (<sub :board.placeholder.state/visible-placeholder-object-in vk))]
                      (when (and @drawn (not= (:item-id object) (:item-id @drawn)))
                        (objects/remove-object-sprite! sprite-layer @drawn)
                        (reset! drawn nil))
                      (when (and object (draw/draw-rect object))
                        (let [object (assoc-in object [:data :order] [2147483647])
                              deps (assoc (draw/object-deps vk object :unicanvas? true) :viewport-key vk)]
                          (reset! drawn object)
                          ;; The original binds the board's theme ($W.ZI) around this for
                          ;; colors resolved while drawing; here every drawn color is a
                          ;; token the renderer's color map resolves for the board's theme.
                          (objects/draw-object-sprite! sprite-layer object
                                                       {:deps (assoc deps :input? false :draw-editor-canvas-content? true)
                                                        :dirty-tracker dirty}))))))
    (facet/add-facet instance f)))
