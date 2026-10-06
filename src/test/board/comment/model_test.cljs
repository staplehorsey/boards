(ns board.comment.model-test
  (:require [board.comment.model :as state]
            [cljs.test :refer [deftest is testing]]))

(defn- comment* [id & {:as data}] {:item-id id :item-type :comment :data data})
(defn- at [ms] (js/Date. ms))

(deftest comment-text-reads-marks-and-mentions
  (is (= "Hi @Ann, look"
         (state/content->text [[:p "Hi " [:ref {:user-id (random-uuid)} "@Ann"] ", " [:b "look"]]])))
  (is (= "one\ntwo" (state/content->text [[:p "one"] [:p {:quote-level 1} "two"]]))))

(deftest threads-are-the-first-comments-and-replies-follow
  (let [children {:a (comment* :a :attached-to-id :obj :published (at 1))
                  :b (comment* :b :attached-to-id :a :published (at 3))
                  :c (comment* :c :attached-to-id :a :published (at 2))
                  :d (assoc (comment* :d :attached-to-id :obj :published (at 4)) :deleted true)}]
    (is (= [:a] (map :item-id (state/threads-in children))))
    (is (= [:c :b] (map :item-id (state/replies-in children :a))))))

(deftest resolved-threads-hide-unless-shown-or-open
  (let [open (comment* :open :resolved (at 1))
        done (comment* :done :resolved (at 2))
        live (comment* :live)]
    (is (= [:live] (map :item-id (state/visible-threads [open done live] false nil))))
    (is (= [:open :done :live] (map :item-id (state/visible-threads [open done live] true nil))))
    (testing "the open thread stays while it is open"
      (is (= [:done :live] (map :item-id (state/visible-threads [open done live] false :done)))))))

(deftest unread-comments-are-the-others-after-the-read-time
  (let [me (random-uuid) other (random-uuid)
        root (comment* :r :user-id other :published (at 10))
        mine (comment* :m :user-id me :published (at 30))
        reply (comment* :p :user-id other :published (at 20))]
    (is (= 2 (state/unread-count root [reply mine] nil me)) "never read: all of the others'")
    (is (= 1 (state/unread-count root [reply mine] (at 15) me)) "only what came after")
    (is (= 0 (state/unread-count root [reply mine] (at 25) me)))))

(deftest anchors-are-an-objects-top-right-or-the-point
  (is (= {:x 150 :y 20} (state/anchor {:data {:rect {:x 100 :y 20 :width 50 :height 40}}} nil)))
  (is (= {:x 5 :y 6} (state/anchor nil {:pos {:x 5 :y 6}}))))
