(ns desktop.tabs.state-test
  (:require [cljs.test :refer [deftest is testing]]
            [desktop.tabs.history.state :as history]
            [desktop.tabs.state :as tabs]
            [uni.flow :as flow]))

(def ws #uuid "22222222-2222-4222-8222-222222222222")
(def a #uuid "00000000-0000-4000-8000-00000000000a")
(def b #uuid "00000000-0000-4000-8000-00000000000b")
(def c #uuid "00000000-0000-4000-8000-00000000000c")

(defn db-with [ts active]
  {:active-workspace-id ws
   ::tabs/root {:all-tabs {ws {:tabs ts :active-tab-id active}}}})

(def three [{:id a :path "/a"} {:id b :path "/b"} {:id c :path "/c"}])

(deftest dragging-reorders-by-half-widths
  (let [rects [{:x 0 :width 100} {:x 100 :width 100} {:x 200 :width 100}]]
    (is (= [0 1 2] (tabs/new-order 40 0 rects)) "less than half way: stays")
    (is (= [1 0 2] (tabs/new-order 60 0 rects)) "past half of the next: they swap")
    (is (= [2 0 1] (tabs/new-order 160 0 rects)))
    (is (= [1 2 0] (tabs/new-order -160 2 rects)))
    (testing "the dragged tab follows the pointer; the others make room"
      (is (= [60 -100 0] (tabs/drag-offsets 60 0 rects 0))))
    (testing "an unpinned tab doesn't go among the pinned ones"
      (is (= [0 0 0] (tabs/drag-offsets -500 1 rects 1)) "clamped at the first unpinned place"))))

(deftest closing-tabs
  (let [db (db-with three b)]
    (testing "the last tab can't be closed"
      (is (= [a] (map :id (tabs/tabs (tabs/close-tab (db-with [{:id a :path "/a"}] a) a))))))
    (testing "closing a tab keeps it to reopen"
      (let [closed (tabs/close-tab db a)]
        (is (= [b c] (map :id (tabs/tabs closed))))
        (is (= b (tabs/active-tab-id closed)))
        (is (flow/sub closed ::history/anything-to-reopen?))
        (is (= [a b c] (sort (map :id (tabs/tabs (tabs/reopen-last-closed-tabs closed))))))))
    (testing "close other tabs leaves the pinned ones"
      (let [db (tabs/toggle-tab-pinned db c)]
        (is (= [c a b] (map :id (tabs/tabs db))) "pinned tabs come first")
        (is (= [c b] (map :id (tabs/tabs (tabs/close-other-tabs db b)))))))))

(deftest duplicating-and-moving-between-tabs
  (let [db (db-with three a)
        dup (tabs/duplicate-tab db a)]
    (is (= 4 (count (tabs/tabs dup))))
    (is (= "/a" (:path (second (tabs/tabs dup)))) "the copy comes right after")
    (is (= (:id (second (tabs/tabs dup))) (tabs/active-tab-id dup)))
    (is (= c (:id (tabs/tab-by-keyboard-index db 9))) "9 is the last tab")
    (is (= b (:id (tabs/tab-by-keyboard-index db 2))))))

(deftest each-tab-has-its-history
  (let [db (-> (db-with three a)
               (tabs/on-navigate "/a2" true)
               (tabs/on-navigate "/a3" true))]
    (is (= "/a3" (:path (tabs/active-tab db))))
    (is (= [{:old-path "/a" :new-path "/a2"} {:old-path "/a2" :new-path "/a3"}] (flow/sub db ::history/history a)))
    (is (= [] (flow/sub db ::history/history b)) "other tabs' histories are their own")
    (testing "going to the same place again adds nothing"
      (is (= 2 (count (flow/sub (tabs/on-navigate db "/a3" true) ::history/history a)))))))
