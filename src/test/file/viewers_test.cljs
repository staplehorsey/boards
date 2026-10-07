(ns file.viewers-test
  (:require [board.multiplayer.state :as mp]
            [cljs.test :refer [deftest is]]
            [file.state.viewers :as viewers]))

(deftest initials-are-the-first-letters-of-two-words
  (is (= "AL" (viewers/initials "Ada Lovelace")))
  (is (= "A" (viewers/initials "ada")))
  (is (= "GB" (viewers/initials "grace brewster hopper")))
  (is (= "" (viewers/initials nil))))

(deftest a-person-with-two-tabs-is-one-viewer
  (let [users {"c2" {:user-id "u1" :name "Ada Lovelace"}
               "c1" {:user-id "u1" :name "Ada Lovelace"}
               "c3" {:user-id "u2" :name "Bo"}}
        vs (viewers/viewers-in users)]
    (is (= ["u1" "u2"] (map :user-id vs)))
    (is (= "c1" (:connection (first vs))) "followed through the first connection")
    (is (= "AL" (:initials (first vs))))))

(deftest who-is-online-in-words
  (is (= "Ada is online" (viewers/online-text [{:name "Ada"}])))
  (is (= "Ada and Bo are online" (viewers/online-text [{:name "Ada"} {:name "Bo"}])))
  (is (= "3 other users online" (viewers/online-text [{:name "A"} {:name "B"} {:name "C"}]))))

(deftest presence-carries-the-view-to-follow
  (let [u (mp/presence-user "u1" {:name "Ada" :view {:x 10 :y 20 :width 300 :height 200}})]
    (is (= {:x 10 :y 20 :width 300 :height 200} (:view u))))
  (is (nil? (:view (mp/presence-user "u1" {:name "Ada" :view {:x 1 :y 2 :width 0 :height 5}}))))
  (is (nil? (:view (mp/presence-user "u1" {:name "Ada"})))))

(deftest presence-carries-the-cells-selected-in-tables
  (let [id "3f2c0b9e-1111-4222-8333-444455556666"
        u (mp/presence-user "u1" {:name "Ada" :cells {id {:anchor [0 1] :focus [1 2] :kind "cells"}}})]
    (is (= {(uuid id) {:anchor [0 1] :focus [1 2] :kind :cells}} (:cells u))))
  (is (nil? (:cells (mp/presence-user "u1" {:name "Ada" :cells {"x" {:anchor [-1 0] :focus [0 0]}}})))))

(deftest following-is-per-board-and-ends-with-the-presence
  (let [db (mp/follow {} :board-1 "c1")]
    (is (= "c1" (get-in db [:board.multiplayer.state/following :board-1])))
    (is (nil? (get-in (mp/unfollow db :board-1) [:board.multiplayer.state/following :board-1])))
    (is (nil? (:board.multiplayer.state/following (mp/clear-presence db))))))
