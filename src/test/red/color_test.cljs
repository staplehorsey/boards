(ns red.color-test
  (:require [cljs.test :refer [deftest is]]
            [red.color :as color]))

(deftest oklch-literals
  (is (= [0.62 0.148288 249 1] (color/parse-oklch "oklch(62% 0.148288 249)")))
  (is (= [0.5 0.1 20 0.5] (color/parse-oklch "oklch(50% 0.1 20 / 50%)")))
  (is (nil? (color/parse-oklch "#fff")))
  (is (= "#FFFFFF" (color/oklch->hex "oklch(100% 0 0)")))
  (is (= "#000000" (color/oklch->hex "oklch(0% 0 0)"))))

(deftest css-helpers
  (is (= "#ff0000" (color/css-str (color/->rgba "#ff0000"))))
  (is (= "rgba(255,0,0,0.5)" (color/with-alpha "red" 0.5)))
  (is (= "#ffffff" (color/tint "#000000" 0)))
  (is (= "#000000" (color/shade "#ffffff" 0)))
  (is (true? (color/dark-text? "#FFFFFF")))
  (is (false? (color/dark-text? "#000000")))
  (is (color/transparent? "transparent")))
