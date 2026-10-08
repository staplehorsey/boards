(ns board.object.render-test
  (:require [cljs.test :refer [deftest is]]
            [board.object.render :as render]
            [geom.paper :as paper]))

(deftest star-path-matches-the-reference
  ;; A star the reference drew with these spikes in this rect.
  (let [o {:data {:object-type :shape :shape-type :star :rect {:x 396 :y 456 :width 240 :height 168}
                  :spikes-size 15
                  :spikes [{:angle 5.992150757868103 :dist 0.9319642430029383} {:angle 0.13500404010859762 :dist 0.1683051809209377} {:angle 0.512011797201545 :dist 0.622825426490005} {:angle 0.905522376807885 :dist 0.5954807234724646} {:angle 1.3776730232343917 :dist 0.8210278081787328} {:angle 1.7309158873964958 :dist 0.9209923304616581} {:angle 2.143401375730945 :dist 0.10095120977924787} {:angle 2.5688974272181984 :dist 0.8576997711854258} {:angle 2.9657549293712586 :dist 0.4535953655639873} {:angle 3.356097135314795 :dist 0.42327484667304827} {:angle 3.9026059782727227 :dist 0.47977988542646754} {:angle 4.286250087632962 :dist 0.1114543722963649} {:angle 4.747253283456883 :dist 0.6099708054637464} {:angle 5.033624801660586 :dist 0.9708294235884649} {:angle 5.541792106839803 :dist 0.6874544375213885}]}}]
    (is (= [[619.17113 522.04593] [636 534.30773] [622.70992 549.4818] [630.8284 567.0652] [609.91566 572.60903] [608.2847 595.02953] [582.58685 591.92735] [568.13508 620.92956] [536.90927 604.59696] [518.2996 624] [499.17718 604.97436] [473.51521 616.7375] [458.11326 595.42533] [429.09074 601.77489] [426.04496 575.99133] [404.01527 570.99189] [410.56635 552.10725] [396 539.12935] [411.37158 526.86745] [406.24522 499.07551] [438.53486 495.83532] [447.47138 475.15998] [471.90894 481.45715] [492.35989 456] [520.04202 475.67604] [537.38693 461.76555] [550.20549 478.96586] [584.22616 466.17534] [595.50069 496.76861] [624.55478 497.31982] [619.17113 522.04593]]
           (paper/segments-of (render/shape-path o))))))

(deftest cloud-path-matches-the-reference
  (let [o {:data {:object-type :shape :shape-type :cloud :rect {:x 804 :y 456 :width 240 :height 168}
                  :spikes-size 11
                  :spikes [{:angle 5.88377678348957 :dist 0.4556877448993947} {:angle 0.13403708907700093 :dist 0.8941802339210451} {:angle 0.6299458075806119 :dist 0.30204294487688044} {:angle 1.2158694019200118 :dist 0.0073976108665958495} {:angle 1.838577738430732 :dist 0.7741176535397872} {:angle 2.3393782737917577 :dist 0.5455068705749186} {:angle 2.9397092736421695 :dist 0.5351609906841537} {:angle 3.5530627667031998 :dist 0.030571342744676544} {:angle 4.022257868886154 :dist 0.42230815513193276} {:angle 4.638265773864426 :dist 0.531803952492944} {:angle 5.199261603928231 :dist 0.7196068000057094}]}}]
    (let [expected [[[1027.50332 510.84529] [0 0] [8.29261 2.56625]] [[1043.56576 527.46202] [-1.64344 -7.71267] [1.64344 7.71267]] [[1035.46334 548.20167] [6.65551 -5.11665] [2.70548 6.8016]] [[1033.39849 568.78519] [4.01594 -6.26171] [-4.01594 6.26171]] [[1014.57909 580.76475] [7.92779 -1.3411] [-7.24345 19.5575]] [[962.01348 605.68553] [22.15174 5.62157] [-7.15204 10.99296]] [[927.67175 623.98279] [14.20871 -0.38804] [-14.20871 0.38804]] [[892.14694 607.59359] [7.88792 10.58221] [-8.85469 4.99042]] [[862.58477 610.01194] [9.71917 3.47098] [-9.71917 -3.47098]] [[843.00708 590.04441] [2.58146 9.07459] [-10.39209 0.30487]] [[816.26645 578.88216] [6.41643 7.3212] [-6.41643 -7.3212]] [[810.52588 552.98311] [-2.80804 8.95833] [-10.98267 -13.69636]] [[817.73458 510.05287] [-14.99585 10.20351] [-0.67699 -7.58012]] [[826.52397 489.85872] [-6.22802 5.17371] [6.22802 -5.17371]] [[849.68176 483.51386] [-8.39753 -1.16655] [4.62929 -11.03463]] [[877.21478 460.88422] [-12.67977 3.19186] [12.67977 -3.19186]] [[913.8948 467.34963] [-10.37971 -7.25644] [8.32662 -8.49549]] [[947.2873 456.35261] [-12.49469 -1.63849] [12.49469 1.63849]] [[975.74931 475.46091] [-5.2523 -10.27616] [12.31616 -2.93909]] [[1011.33698 481.78068] [-10.12849 -6.92488] [10.12849 6.92488]] [[1027.50332 510.84529] [-0.0674 -11.40577] [0 0]]]
          actual (paper/segments-of (render/shape-path o))]
      (is (= (count expected) (count actual)))
      (doseq [[e a] (map vector expected actual)] (is (= e a))))))

(deftest the-gutter-of-line-numbers-matches-the-original
  ;; Measured on the reference: 5 and 13 lines at size s (code font 12.75px), m (15.3px) and l (17.85px).
  (is (= {:width 23 :pad 27 :x 11.5} (render/code-gutter 12.75 5)))
  (is (= {:width 28 :pad 33 :x 14} (render/code-gutter 15.3 13)))
  (is (= {:width 31 :pad 36 :x 15.5} (render/code-gutter 17.85 13))))

(deftest a-shape-grows-from-the-size-it-was-drawn-at
  (let [shape (fn [rect ideal]
                {:data (cond-> {:object-type :shape :shape-type :rectangle :rect rect
                                :content {:a {:tag :p :idx "1" :content ["Hi"]}}}
                         ideal (assoc :ideal-size ideal))})
        rect-of #(get-in (#'render/grown-to-text %) [:data :rect])]
    (is (= {:x 10 :y 20 :width 200 :height 100} (rect-of (shape {:x 10 :y 20 :width 100 :height 40} {:width 200 :height 100})))
        "the text is short: it is its drawn size again")
    (is (= {:x 10 :y 20 :width 100 :height 40} (rect-of (shape {:x 10 :y 20 :width 100 :height 40} nil)))
        "without an ideal size, its rect")))

(deftest mentions-have-hitboxes-that-name-what-they-point-at
  (let [item (random-uuid)
        lines [{:idx "a" :height 24
                :runs [{:x 0 :width 40 :text "See " :marks [] :ids []}
                       {:x 40 :width 60 :text "@Plan" :marks [[:ref {:item-id item}]] :ids [1]}
                       {:x 100 :width 30 :text "@Bob" :marks [[:ref {:user-id "u1"}]] :ids [2]}]}]
        boxes (#'render/link-hitboxes lines 10 20 18)]
    (is (= 2 (count boxes)))
    (is (= {:id "a-1" :tag :ref :item-id item} (:element (first boxes))))
    (is (= {:id "a-2" :tag :ref :user-id "u1"} (:element (second boxes))))
    (is (= {:x 50 :width 60} (select-keys (:box (first boxes)) [:x :width])))))
