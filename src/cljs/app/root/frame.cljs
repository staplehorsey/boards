(ns app.root.frame
  "The full-window frame every root view renders into, and the overlay layers
  (tooltips, snackbars, context menus) that sit above it.
  Original: Lpg and $W.Rie (main.js:458198, 236809)."
  (:require [app.context-menu.views :as context-menu]
            [app.keyboard.views :as keyboard]
            [app.root.state]
            [app.snackbar.views :as snackbar]
            [common.tooltip :as tooltip]
            [reagent.core :as r]
            [red.props :as props]
            [uni.core :refer [css cx]]
            [uni.flow :as flow]))

(defn with-layers
  "Appends the overlay layers to a frame's hiccup."
  [frame]
  (conj frame
        [tooltip/tooltip-layer {:class (css :z-index 2000)}]
        [snackbar/snackbar-layer {:class (css :z-index 2001)}]
        [context-menu/context-menu-layer {:class (css :z-index 2001)}]))

(defn frame
  "[frame attrs? & children]: a positioned flex column filling the window.
  While a page-wide cursor is set (e.g. resizing), every element inherits it."
  [& args]
  (let [[attrs children] (props/split-props args)
        cursor (flow/<sub :app.root.state/cursor)]
    (with-layers
      (into [:div (r/merge-props {:class (cx (css :position :relative :width "100%" :height "1px" :flex 1 :display :flex
                                                  :flex-direction :column :align-items :stretch :background-color (v :bg-page))
                                             (when cursor (css "& *" {:cursor :inherit})))
                                  :style {:cursor cursor}}
                                 attrs)
             [keyboard/global-shortcuts]
             [:style "html {overflow:hidden}"]]
            children))))
