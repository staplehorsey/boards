(ns editor.ref.plugins.search-menu.state-test
  (:require [cljs.test :refer [deftest is]]
            [common.reactions.state.emoji :as emoji-state]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [editor.ref.plugins.search-menu.state :as state]
            [items.state.mention-suggestions :as suggestions]))

(def id #uuid "00000000-0000-4000-8000-0000000000dd")
(def vk {:draft-id id})
(def ann #uuid "00000000-0000-4000-8000-0000000000a1")

(defn- typed
  "A draft of `text` with the caret at its end, and the menu opened on the
  trigger at `start`."
  [text start trigger mode]
  (let [db (-> {} (input/make-draft id text)
               (assoc-in [::suggestions/root id :suggestions]
                         [{:kind :user :user-id ann :name "Ann Lee" :email "ann@example.com"}])
               (emoji-state/set-emojis {:emojis {"smile" {:skins [{:native "😄"}]}}}))
        [[bid _]] (input/sorted-blocks (input/object db vk id))]
    [(-> db (assoc ::input/caret [bid (count text)]) (state/open vk id bid start trigger mode)) bid]))

(deftest the-query-is-what-follows-the-trigger
  (let [[db _] (typed "Hello @an" 6 "@" :mention)]
    (is (= "an" (state/query db (::state/open db))))))

(deftest a-mention-puts-the-name-in-a-ref
  (let [[db bid] (typed "Hello @an" 6 "@" :mention)
        rs (state/results db)]
    (is (= ["Ann Lee"] (map :title rs)))
    (let [db (state/choose db)
          o (input/object db vk id)
          content (input/block-content o bid)]
      (is (= "Hello @Ann Lee " (nodes/text content)))
      (is (some #(and (vector? %) (= :ref (first %)) (= {:user-id ann} (second %))) content))
      (is (nil? (::state/open db)))
      (is (= [bid 15] (input/caret db))))))

(deftest the-menu-goes-when-the-caret-leaves-it
  (let [[db bid] (typed "Hello @an" 6 "@" :mention)
        db (assoc db ::input/caret [bid 3])]
    (is (nil? (::state/open (state/refresh db))))))

(deftest an-emoji-menu-puts-the-emoji
  (let [[db bid] (typed "Hi :smi" 3 ":" :emoji)]
    (is (= ["smile"] (map :title (state/results db))))
    (let [db (state/choose db)]
      (is (= "Hi 😄" (nodes/text (input/block-content (input/object db vk id) bid)))))))

(deftest the-first-person-mentioned-brings-the-hint-once
  (reset! state/hint-seen false)
  (let [[db bid] (typed "Hello @an" 6 "@" :mention)
        db (state/choose db)]
    (is (= {:block-id bid :start 6} (::state/hint db)))
    (is (nil? (::state/hint (state/dismiss-hint db))))
    (let [[db2 _] (typed "Hello @an" 6 "@" :mention)]
      (is (nil? (::state/hint (state/choose db2)))))))
