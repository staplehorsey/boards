(ns board.plan.task.object-test
  (:require [board.plan.task.object :as state]
            [cljs.test :refer [deftest is testing]]))

(deftest edit-nodes-keeps-untouched-keys
  (let [nodes (state/title-nodes "hello")
        ks (vec (keys nodes))]
    (testing "an insertion in the middle"
      (let [n (state/edit-nodes nodes "hello" "helXlo")]
        (is (= "helXlo" (apply str (vals n))))
        (is (every? (set (keys n)) ks))))
    (testing "a deletion keeps the others' keys"
      (let [n (state/edit-nodes nodes "hello" "hllo")]
        (is (= "hllo" (apply str (vals n))))
        (is (= [(ks 0) (ks 2) (ks 3) (ks 4)] (vec (keys n))))))
    (testing "nodes that do not spell the title are made afresh"
      (is (= "ab" (apply str (vals (state/edit-nodes nil "x" "ab"))))))
    (testing "everything deleted"
      (is (nil? (state/edit-nodes nodes "hello" ""))))))

(defn- measure [text fs] (* 0.5 fs (count text)))

(defn- card [& {:keys [size ref width] :or {size :m width 288}}]
  {:item-id #uuid "11111111-1111-1111-1111-111111111111"
   :data {:object-type :task :size size :style {:color :blue}
          :rect {:x 100 :y 200 :width width :height (state/card-height size)}
          :task-ref ref}})

(deftest description-completion
  (let [d {"a" {:tag :p :idx "1" :content ["Notes"]}
           "b" {:tag :checklist :idx "2" :content ["one"] :checked? true}
           "c" {:tag :checklist :idx "3" :content ["two"]}}]
    (is (= {:done 1 :total 2} (state/completion d)))
    (is (nil? (state/completion {"a" {:tag :p :idx "1" :content ["x"]}})))
    (is (true? (state/description? d)))
    (is (false? (state/description? {"a" {:tag :p :idx "1" :content []}})))
    (is (true? (state/description? {"a" {:tag :checklist :idx "1" :content []}})))))

(deftest badges-in-order
  (let [ref {:followers #{"me"} :completion {:done 1 :total 3} :tags [{:label "bug"} {:label "ui"}]}
        o (card :ref ref)]
    (testing "comments, the bell, the checklist and the tags"
      (is (= [[:comments 2] [:following] [:completion {:done 1 :total 3}] [:tag {:label "bug"}] [:tag {:label "ui"}]]
             (state/badges o {:user-id "me" :unread 2}))))
    (testing "no comments badge without threads, no bell for someone who does not follow"
      (is (= [[:completion {:done 1 :total 3}] [:tag {:label "bug"}] [:tag {:label "ui"}]]
             (state/badges o {:user-id "you" :unread nil}))))
    (testing "an archived or deleted card shows none"
      (is (nil? (state/badges (card :ref (assoc ref :archived? true)) {:user-id "me" :unread 0})))
      (is (nil? (state/badges (card :ref (assoc ref :deleted? true)) {:user-id "me" :unread 0}))))))

(deftest badge-row-layout
  (let [o (card :ref {:followers #{"me"} :completion {:done 1 :total 3} :tags [{:label "bug"}]})
        badges (state/badges o {:user-id "me" :unread 0})
        row (state/layout-badges o badges measure)
        rects (map second row)]
    (testing "left to right from the card's left padding, a gap after each"
      (is (= 4 (count row)))
      (is (= 112 (:x (first rects))))
      (is (= (+ 112 17 10) (:x (second rects))))
      (is (= (+ 112 17 10 15 10) (:x (nth rects 2)))))
    (testing "the sizes of the fixed badges"
      (is (= {:width 17 :height 17} (select-keys (first rects) [:width :height])))
      (is (= {:width 15 :height 17} (select-keys (second rects) [:width :height]))))
    (testing "a chip is its text, its padding and the icon with its gap wide"
      (is (= (+ (measure "1/3" 13) 12 14) (:width (nth rects 2)))))
    (testing "a badge that does not fit in the footer is left out with the rest"
      (is (empty? (state/layout-badges (card :ref {} :width 40) [[:completion {:done 1 :total 3}]] measure))))))

(deftest stamps
  (is (= "DELETED" (first (state/stamp (card :ref {:deleted? true :archived? true})))))
  (is (= "ARCHIVED" (first (state/stamp (card :ref {:archived? true})))))
  (is (nil? (state/stamp (card :ref {}))))
  (testing "letters spaced out in a pill at the card's top left"
    (let [[_ [_ rect] [_ _ text]] (state/stamp-gfx (card :ref {:archived? true}) nil measure)]
      (is (= 112 (:x rect)))
      (is (= (+ 200 12) (:y rect)))
      (is (= "A R C H I V E D" text)))))
