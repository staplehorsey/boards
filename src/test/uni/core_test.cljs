(ns uni.core-test
  (:require [cljs.test :refer [deftest is]]
            [uni.core :refer [css cx]]))

(deftest css-resolves-original-classes
  (is (= "us-095ad1d2 us-4c8942f4 us-687a0a88" (css :display :flex :flex-direction :column :flex-grow 1)))
  (is (= "us-7d4921e8" (css "&:hover" {:background-color "oklch(68% .112508 184)"})))
  (is (= "us-a9593f09" (css ".us-ba667637:hover &" {:background-color (v :bg-switch-hover)}))))

(deftest cx-later-class-wins
  (is (= "us-095ad1d2" (cx (css :display :flex))))
  (is (= (css :display :none) (cx (css :display :flex) (css :display :none))))
  (is (= "us-095ad1d2 extra" (cx (css :display :flex) nil false "extra"))))

(deftest cx-of-cx-merges-per-property
  ;; The action bar's zoom label: the 56px width passed down as a nested cx
  ;; replaces the button's own 37px width (as in the reference DOM).
  (is (= (cx (css :border-radius 0) (css :padding-block "9px") (css :width "56px"))
         (cx (css :width "37px") (css :border-radius 0) (cx (css :padding-block "9px") (css :width "56px")))))
  (is (= "us-4ebff96e us-a387e0df us-80f041eb"
         (cx (cx "us-4ebff96e us-a387e0df") (cx (css :width "37px"))))))

(deftest cx-of-cx-keeps-pseudo-element-classes
  (let [inner (cx (css :text-align :left) [(css "&::placeholder" {:color (v :fg-subtlest)}) (css "&::placeholder" {:opacity 1})])]
    (is (= inner (cx inner)))
    (is (= (cx inner (css :cursor :text)) (cx (css :text-align :left) [(css "&::placeholder" {:color (v :fg-subtlest)}) (css "&::placeholder" {:opacity 1})] (css :cursor :text))))))

(deftest selector-block-classes-merge-per-property
  ;; "&::placeholder" color and opacity are separate properties, so both survive.
  (is (= "us-86e79ae0 us-6f897a9f us-27c07008 us-193fa91d us-571392bc us-697757cf us-1ef2e975 us-5f796b66 us-968353c9 us-0b800491 us-28dbf9bd us-ead932ae us-a7164f45 us-3cadfafb"
         (cx (cx (css :font-family "Dinsical,system-ui,sans-serif" :font-size "15px" :font-weight 500 :line-height 1 "us-86e79ae0")
                 (css :border-color "#0000" :border-width "2px" :border-style :solid)
                 (css :border-radius "6px" :display :block)
                 (css :line-height "24px")
                 (css :padding-inline "2px")
                 (css :text-align :left)
                 nil
                 [(css "&::placeholder" {:color (v :fg-subtlest)}) (css "&::placeholder" {:opacity 1})])
             (css :width :fit-content :max-width "100%")
             (css :cursor :text)))))

