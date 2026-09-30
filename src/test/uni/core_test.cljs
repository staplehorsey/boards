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
