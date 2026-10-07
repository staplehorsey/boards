(ns board.canvas.facets.tip
  "Highlights the template tips of the open board: a padded, outlined rect
  around each tip object, orange while highlighting where tips can be set,
  red while the remove button is hovered. Original: UYh (with OYh for the
  rects, W4d and X4d for the colors; main.js:341706-341731)."
  (:require [board.canvas.facet :as facet]
            [items.state.select]
            [items.state.tip :as tip]
            ["/red/canvas/index.js" :as unicanvas]
            [uni.flow :refer [<sub]]))

(defn add
  "Adds the tip facet to `instance`. Original: UYh."
  [instance]
  (let [vk (facet/viewport-key instance)
        ^js uc (facet/uc instance)
        ^js layer (unicanvas/createRectLayer uc)
        f (facet/facet :tip)
        file-id (:file-id vk)]
    (.setHidden layer true)
    (facet/track! f :tips
                  (fn []
                    ;; Only the selected file's viewport highlights (p5b).
                    (let [t (when (= file-id (<sub :items.state.select/item-id))
                              (<sub :items.state.tip/file-highlight-type file-id))
                          {:keys [background border]} (tip/highlight-colors t)]
                      (if t
                        (do (.setStyle layer #js {:staticPadding 6 :staticBorderWidth 2
                                                  :backgroundColor background :borderColor border})
                            (.setHidden layer false)
                            (.clear layer)
                            (doseq [[id object] (<sub :items.state.tip/tips file-id)
                                    :let [r (get-in object [:data :rect])]
                                    :when r]
                              (.addOrReplaceRect layer (str id) (clj->js r))))
                        (do (.clear layer)
                            (.setHidden layer true))))))
    (facet/add-facet instance f)))
