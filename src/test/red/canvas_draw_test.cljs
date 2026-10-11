(ns red.canvas-draw-test
  (:require [cljs.test :refer [deftest is]]
            [red.canvas.draw :as draw]))

(deftest a-mapped-fill-keeps-its-opacity
  ;; A filled icon's shapes are #444 at 30%, the #444 mapped to the object's text color token.
  (is (= "text/white/0.3" (draw/fill-style {:fill "#444" :fill-opacity 0.3 :color-mapping {"#444" "text/white"}})))
  (is (= "text/white" (draw/fill-style {:fill "#444" :color-mapping {"#444" "text/white"}})))
  (is (= "rgba(255,0,0,0.5)" (draw/fill-style {:fill "#444" :fill-opacity 0.5 :color-mapping {"#444" "red"}})))
  (is (= "rgba(255,0,0,0.5)" (draw/fill-style {:fill "red" :fill-opacity 0.5})))
  (is (= "text/white/0.5" (draw/stroke-style {:stroke "#444" :stroke-opacity 0.5 :color-mapping {"#444" "text/white"}}))))
