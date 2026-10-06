(ns page.outline.state-test
  (:require [cljs.test :refer [deftest is testing]]
            [page.outline.state :as o]))

(defn- block [idx tag text] {:tag tag :idx idx :content (if (seq text) [text] [])})

(deftest the-outline-lists-the-title-and-the-headings-with-text
  (let [content {:a (block "1" :title "Doc")
                 :b (block "2" :p "text")
                 :c (block "3" :h1 "One")
                 :d (block "4" :h2 "")
                 :e (block "5" :h3 "Three")}]
    (is (= [:a :c :e] (map first (o/outline-blocks content))))))

(deftest the-reader-is-at-the-first-heading-still-below-the-top
  (let [tops [[:a 50] [:b 300] [:c 900]]]
    (testing "scrolled to the top"
      (is (= :a (o/highlighted-block-id tops 0 800 nil))))
    (testing "the first heading is off the top"
      (is (= :b (o/highlighted-block-id tops 100 900 nil))))
    (testing "past the last one, the last stays"
      (is (= :c (o/highlighted-block-id tops 1000 1800 nil))))
    (testing "a clicked heading stays while it is in view"
      (is (= :c (o/highlighted-block-id tops 0 1000 :c)))
      (is (= :a (o/highlighted-block-id tops 0 800 :c))))))
