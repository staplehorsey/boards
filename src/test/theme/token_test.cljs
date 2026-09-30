(ns theme.token-test
  (:require [cljs.test :refer [deftest is]]
            [theme.model :as m]
            [theme.model.token :as token]))

(deftest sticky-fill
  (let [theme (m/resolve-theme nil)]
    (is (= "#730FC3" (m/csscol theme :dark-purple)))
    (is (= "#c79fe7" (token/token->csscol :sticky-fill :dark-purple theme :whimsy)))
    (is (= "#c79fe7" ((token/light-color-map theme) "sticky-fill/dark-purple")))
    (is (= "#F0F4F7" ((token/light-color-map theme) "canvas/canvas")))))
