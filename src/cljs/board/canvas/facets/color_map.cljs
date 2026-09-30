(ns board.canvas.facets.color-map
  "Resolves theme token colors (\"sticky-fill/yellow\") for the renderer in the
  current color mode."
  (:require [board.canvas.facet :as facet]
            [color-mode.state :as color-mode]
            [theme.model.token :as token]
            [theme.state :as theme]
            [uni.flow :refer [<sub]]))

(defn add [instance]
  (let [file-id (:file-id (facet/viewport-key instance))
        ^js uc (facet/uc instance)
        f (facet/facet :color-map)]
    (facet/track! f :color-map
                  (fn []
                    (let [mode (<sub ::color-mode/effective-color-mode)
                          theme (<sub ::theme/theme file-id)]
                      (.setColorMap uc (if (= :dark mode) (token/dark-color-map theme) (token/light-color-map theme))))))
    (facet/add-facet instance f)))
