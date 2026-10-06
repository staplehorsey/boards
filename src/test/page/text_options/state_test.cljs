(ns page.text-options.state-test
  (:require [cljs.test :refer [deftest is testing]]
            [page.text-options.state :as t]
            [uni.flow :as flow]))

(defn- db [scale width] {:user {:data {:doc (cond-> {} scale (assoc :font-scale scale) width (assoc :text-width width))}}})

(defn- scale [db] (flow/sub db ::t/font-scale))
(defn- width [db] (flow/sub db ::t/text-width))

(deftest defaults-are-medium-and-narrow
  (is (= :m (scale {})))
  (is (= :narrow (width {})))
  (is (= {:font-size 18 :line-height 26 :ideal-text-width 700} (flow/sub {} ::t/metrics))))

(deftest sizes-and-widths-of-the-themes
  (is (= {:font-size 20 :line-height 30 :ideal-text-width 1050} (flow/sub (db :l :wide) ::t/metrics)))
  (is (= {:font-size 16 :line-height 22 :ideal-text-width 700} (flow/sub (db :s :narrow) ::t/metrics))))

(deftest scaling-down-steps-through-the-sizes-then-widens
  (testing "large, medium, small, then the column goes wide"
    (let [d (t/scale-down (db :l :narrow))]
      (is (= :m (scale d)))
      (let [d (t/scale-down d)]
        (is (= :s (scale d)))
        (is (= :narrow (width d)))
        (let [d (t/scale-down d)]
          (is (= :wide (width d)))
          (is (= :s (scale d)) "and stays there")
          (is (= :wide (width (t/scale-down d)))))))))

(deftest scaling-up-steps-through-the-sizes-then-narrows
  (let [d (t/scale-up (db :s :wide))]
    (is (= :m (scale d)))
    (let [d (t/scale-up d)]
      (is (= :l (scale d)))
      (is (= :wide (width d)))
      (let [d (t/scale-up d)]
        (is (= :narrow (width d)))
        (is (= :l (scale d)))))))
