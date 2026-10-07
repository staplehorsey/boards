(ns theme.adopt-colors-test
  (:require [cljs.test :refer [deftest is]]
            [theme.model :as m]))

(deftest a-custom-color-the-board-lacks-is-added-as-it-is
  (let [[saved mapping] (m/adopt-colors {} {:custom-a {:css-color "#123456" :custom? true :idx "5"}})]
    (is (= {} mapping))
    (is (= "#123456" (get-in saved [:colors :custom-a :css-color])))
    (is (true? (get-in saved [:colors :custom-a :custom?])))))

(deftest a-color-the-board-has-by-value-stands-for-it
  (let [start (first (m/adopt-colors {} {:custom-a {:css-color "#123456" :custom? true :idx "5"}}))
        [saved mapping] (m/adopt-colors start {:custom-b {:css-color "#123456" :custom? true}})]
    (is (= {:custom-b :custom-a} mapping))
    (is (nil? (get-in saved [:colors :custom-b])))))

(deftest a-key-the-board-uses-for-another-color-gets-a-new-key
  (let [start (first (m/adopt-colors {} {:custom-a {:css-color "#123456" :custom? true :idx "5"}}))
        [saved mapping] (m/adopt-colors start {:custom-a {:css-color "#abcdef" :custom? true :idx "9"}})
        k (:custom-a mapping)]
    (is (and k (not= :custom-a k)))
    (is (= "#abcdef" (get-in saved [:colors k :css-color])))
    (is (= "#123456" (get-in saved [:colors :custom-a :css-color])))
    (is (m/custom-color? (m/resolve-theme saved) k))))

(deftest default-colors-are-the-boards-own
  (let [[saved mapping] (m/adopt-colors {} {:red {:css-color "oklch(60% 0.1775 16)"} :white {}})]
    (is (= {} mapping))
    (is (= {} saved))))

(deftest a-default-color-the-board-recolored-keeps-its-meaning
  ;; The source board made :red pink: pasted here, where :red is red, it needs a color of its own.
  (let [[saved mapping] (m/adopt-colors {} {:red {:css-color "#ff66aa"}})
        k (:red mapping)]
    (is (and k (not= :red k)))
    (is (= "#ff66aa" (get-in saved [:colors k :css-color])))))
