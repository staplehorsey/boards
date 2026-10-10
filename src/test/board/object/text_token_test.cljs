(ns board.object.text-token-test
  "The color an object's text is edited in: its token per kind, and that it reads on the
  object's fill in both color modes."
  (:require [cljs.test :refer [deftest is testing]]
            [board.object.render :as render]
            [red.color :as color]
            [theme.model :as m]
            [theme.model.token :as token]
            [thi.ng.color.core :as col]))

(defn- rgb [s]
  (let [c (col/as-rgba (color/->rgba s))]
    {:r (* 255 (col/red c)) :g (* 255 (col/green c)) :b (* 255 (col/blue c))}))

(defn- contrast [a b] (color/contrast-ratio (rgb a) (rgb b)))

(deftest text-tokens-by-kind
  (is (= "text/white" (render/text-token {:data {:object-type :shape}})))
  (is (= "text/red" (render/text-token {:data {:object-type :shape :style {:color :red}}})))
  (is (= "sticky-text/dark-purple" (render/text-token {:data {:object-type :simple-note}})))
  (is (= "text-col/default" (render/text-token {:data {:object-type :text}})))
  (is (= "text/white" (render/text-token {:data {:object-type :mindmap}})))
  (is (= "text/silver" (render/text-token {:data {:object-type :connector}})))
  (is (= "text-col/red" (render/text-token {:data {:object-type :connector :style {:text-color :red}}})))
  (is (= "card-input-text/blue" (render/text-token {:data {:object-type :task}})))
  (is (nil? (render/text-token {:data {:object-type :w-button}}))))

(deftest sticky-and-card-text-reads-on-its-fill
  ;; The text of a sticky note of every color, and of a card being edited, against its fill.
  (doseq [mode [:light :dark]
          k (keys (:colors m/default-theme))]
    (testing (str mode " " k)
      (is (<= 3 (contrast (token/token->csscol :sticky-text k nil mode) (token/token->csscol :sticky-fill k nil mode))))
      (is (<= 3 (contrast (token/token->csscol :card-input-text k nil mode) (token/token->csscol :card-input-bg k nil mode)))))))
