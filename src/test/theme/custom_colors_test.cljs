(ns theme.custom-colors-test
  (:require [cljs.test :refer [deftest is]]
            [theme.model :as m]))

(def theme
  (m/resolve-theme
   {:colors {:custom-b {:name "Custom color" :css-color "#2C9D6B" :custom? true :idx "b"}
             :custom-a {:name "Custom color" :css-color "#E5337A" :custom? true :idx "a"}
             :custom-c {:name "Custom color" :css-color "#112233" :custom? true :idx "c" :deleted "2026-01-01"}}}))

(deftest custom-color-keys-are-ordered-and-skip-deleted
  (is (= [:custom-a :custom-b] (m/custom-color-keys theme)))
  (is (= [] (m/custom-color-keys (m/resolve-theme nil)))))

(deftest custom-colors-are-named-by-place
  (is (= "Custom 1" (m/color-name theme :custom-a)))
  (is (= "Custom 2" (m/color-name theme :custom-b)))
  (is (= "Blue" (m/color-name theme :blue))))

(deftest custom-colors-resolve
  (is (= "#E5337A" (m/csscol theme :custom-a)))
  (is (true? (m/custom-color? theme :custom-c))))
