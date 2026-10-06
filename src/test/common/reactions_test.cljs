(ns common.reactions-test
  (:require [cljs.test :refer [deftest is]]
            [common.reactions.state :as reactions]
            [common.reactions.state.emoji :as emoji]))

(deftest custom-emoji-names-follow-the-originals-pattern
  (is (reactions/valid-name? "party-parrot"))
  (is (reactions/valid-name? "a_1"))
  (is (not (reactions/valid-name? "a")))
  (is (not (reactions/valid-name? "Party")))
  (is (not (reactions/valid-name? "has space")))
  (is (not (reactions/valid-name? (apply str (repeat 33 "x"))))))

(deftest custom-emoji-ids-carry-the-prefix
  (is (= "emoji-id-abc" (reactions/emoji-id "abc")))
  (is (reactions/custom-emoji-id? "emoji-id-abc"))
  (is (not (reactions/custom-emoji-id? "😀")))
  (is (not (reactions/custom-emoji-id? nil))))

(deftest the-workspaces-emojis-are-kept-by-name-with-picker-ids
  (let [db (reactions/set-custom-emojis {} "w" [{:emoji-id "2" :name "b" :url "/assets/2"}
                                                {:emoji-id "1" :name "a" :url "/assets/1"}])]
    (is (= ["a" "b"] (map :name (get-in db [:common.reactions.state/custom-emojis "w"]))))
    (is (= ["emoji-id-1" "emoji-id-2"] (map :id (get-in db [:common.reactions.state/custom-emojis "w"]))))))

(deftest the-picker-gets-one-custom-category
  (is (nil? (emoji/custom-category [])))
  (is (= [{:id "custom" :name "Custom"
           :emojis [{:id "emoji-id-1" :name "a" :keywords ["a"] :skins [{:src "/assets/1"}]}]}]
         (emoji/custom-category [{:id "emoji-id-1" :name "a" :url "/assets/1" :emoji-id "1"}]))))
