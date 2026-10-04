(ns board.freehand.views.color
  "The freehand toolbar's color picker menu. Original: context-menu*
  :board.freehand.views.color/color-picker (main.js:491123)."
  (:require [app.context-menu.views :as context-menu]
            [board.contextbar.views.color :as color]
            [board.freehand.state]
            [board.tool.state]
            [items.state.select]
            [theme.model]
            [theme.model.token :as token]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

(defmethod context-menu/context-menu* ::color-picker [_]
  (let [kind (<sub :board.tool.state/active-sec-tool-type)
        theme (<sub :theme.state/theme (<sub :items.state.select/item-id))]
    [color/palette {:class "us-0758a456 us-906733b2" :arrow-pos :left
                    :theme (theme.model/resolve-theme theme)
                    :colors (<sub :board.freehand.state/available-colors kind)
                    :active-color (<sub :board.freehand.state/active-color kind)
                    ;; Original: sPg (the marker leaves out the palest colors).
                    :disabled-colors (when (= kind :freehand/marker) #{:white :light-gray :silver})
                    :fill-fn #(token/token->csscol :freehand-stroke %2 theme :light)
                    :on-change #(flow/dispatch :board.freehand.state/set-last-color-choice %)}]))
