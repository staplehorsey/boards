(ns board.plan.note.object-test
  (:require [board.plan.note.object :as note]
            [cljs.test :refer [deftest is testing]]))

(defn- note-with
  ([title] (note-with title "" {}))
  ([title description] (note-with title description {}))
  ([title description data]
   {:item-id :n :parent-id :board :item-type :object
    :data (merge {:object-type :note :size :m :style {:color :blue}
                  :rect {:x 100 :y 200 :width 216 :height 108}
                  :content (note/content title description)}
                 data)}))

(deftest content-is-a-title-and-a-description
  (let [n (note-with "Plan" "Details")]
    (is (= "Plan" (note/title-text n)))
    (is (= "Details" (note/description-text n)))
    (is (true? (note/description? n)))
    (is (false? (note/empty-note? n)))
    (testing "the title block comes before the description"
      (is (= [:title :p] (map (comp :tag val) (sort-by (comp :idx val) (get-in n [:data :content]))))))
    (testing "a note without text is empty"
      (is (true? (note/empty-note? (note-with ""))))
      (is (false? (note/description? (note-with "Only a title")))))
    (testing "changing the title keeps the description and the ids"
      (let [n2 (note/with-title n "New plan")]
        (is (= "New plan" (note/title-text n2)))
        (is (= "Details" (note/description-text n2)))
        (is (= (set (keys (get-in n [:data :content]))) (set (keys (get-in n2 [:data :content])))))))
    (testing "the editor's paragraph is the title"
      (let [block (note/title-block n)]
        (is (= 1 (count block)))
        (is (= :p (:tag (val (first block)))))
        (is (= ["Plan"] (:content (val (first block)))))))))

(deftest sizes-set-the-notes-height-and-text
  (is (= 44 (:height (note/min-size (note-with "x" "" {:size :xs})))))
  (is (= 108 (:height (note/min-size (note-with "x")))))
  (is (= 228 (:height (note/min-size (note-with "x" "" {:size :l0})))))
  (testing "l1 is l0"
    (is (= :l0 (note/card-size (note-with "x" "" {:size :l1})))))
  (testing "in a stack the stack's size rules"
    (is (= :xs (note/card-size (note-with "x" "" {:parent-object-id :s :stack-size :xs}))))))

(deftest the-footer-lists-what-the-note-has
  (let [n (note-with "Plan" "Details" {:follower-ids #{:me} :assignee-id :you})]
    (is (= [[:description] [:watching] [:assignee :you]] (note/badges n {:user-id :me})))
    (is (= [[:description] [:watching] [:comments 2] [:assignee :you]] (note/badges n {:user-id :me :comment-count 2})))
    (testing "a note with threads, all read, still shows the (empty) comments badge"
      (is (= [[:description] [:watching] [:comments 0] [:assignee :you]] (note/badges n {:user-id :me :comment-count 0}))))
    (is (= [] (note/badges (note-with "x") {:user-id :me})))
    (testing "the footer sits at the bottom right, a badge a step from the next"
      (let [{:keys [footer badges]} (note/footer-rects n 3)]
        (is (= 3 (count badges)))
        (is (= 20 (:width (first badges))))
        (is (= 28 (- (:x (second badges)) (:x (first badges)))))
        (is (= (+ 100 216) (+ (:x footer) (:width footer))))
        (is (= (+ 200 108) (+ (:y footer) (:height footer))))))))

(deftest a-rich-description-is-several-blocks
  (let [n (note-with "Plan" "Details")
        blocks [[:b1 {:tag :h2 :idx "a" :content ["Goals"]}] [:b2 {:tag :ul :idx "b" :content ["One"]}]]
        r (note/with-description-blocks n blocks)]
    (testing "after the title, in order, with the text readable"
      (is (= [:title :h2 :ul] (map (comp :tag val) (sort-by (comp str :idx val) (get-in r [:data :content])))))
      (is (= "Plan" (note/title-text r)))
      (is (= "Goals\nOne" (note/description-text r)))
      (is (true? (note/description? r))))
    (testing "its blocks come back"
      (is (= [:h2 :ul] (map (comp :tag second) (note/description-blocks r)))))
    (testing "changing the title keeps them, ids and all"
      (let [t (note/with-title r "New")]
        (is (= "New" (note/title-text t)))
        (is (= (note/description-blocks r) (note/description-blocks t)))))
    (testing "a note without a title gets one"
      (let [r (note/with-description-blocks (assoc-in n [:data :content] {}) blocks)]
        (is (= "" (note/title-of r)))
        (is (= 2 (count (note/description-blocks r))))))))

(deftest the-vote-bubble-sits-in-the-bottom-right-corner
  (testing "40 wide, clear of what the size reserves"
    (is (= {:cx 286 :cy 281 :r 20} (note/vote-circle (note-with "x"))) "medium: 100+216-10-20, 200+108-7-20")
    (is (= {:cx 292 :cy 284 :r 20} (note/vote-circle (note-with "x" "" {:size :xs}))))))
