(ns editor.core.model.emoji-test
  (:require [cljs.test :refer [deftest is testing]]
            [editor.core.model.emoji :as emoji]
            [editor.core.model.html :as html]))

(def emojis {"smile" {:id "smile" :skins [{:native "😄"}]}
             "+1" {:id "+1" :skins [{:native "👍"}]}})
(def aliases {"thumbsup" "+1"})

(deftest shortcodes
  (testing "known names become emojis, aliases too"
    (is (= "a 😄 b" (emoji/replace-shortcodes "a :smile: b" emojis aliases)))
    (is (= "👍" (emoji/replace-shortcodes ":thumbsup:" emojis aliases))))
  (testing "unknown names stay, and the colon that closed one opens the next"
    (is (= "a :nope: b" (emoji/replace-shortcodes "a :nope: b" emojis aliases)))
    (is (= ":nope😄" (emoji/replace-shortcodes ":nope:smile:" emojis aliases))))
  (testing "no emojis loaded: text as it was"
    (is (= ":smile:" (emoji/replace-shortcodes ":smile:" {} {})))))

(deftest restrict
  (testing "a block the target has no tag for joins the block before"
    (let [out (html/restrict [{:tag :p :leaves [{:text "a" :marks []}]}
                              {:tag :h1 :leaves [{:text "b" :marks []}]}]
                             {:block-tags #{:p}})]
      (is (every? #(= :p (:tag %)) out))))
  (testing "quote levels go when quotes are not supported"
    (let [out (html/restrict [{:tag :p :quote-level 1 :leaves []}] {:block-tags #{:p}})]
      (is (= 0 (:quote-level (first out)))))))
