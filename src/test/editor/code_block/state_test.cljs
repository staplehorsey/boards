(ns editor.code-block.state-test
  (:require [cljs.test :refer [deftest is]]
            [editor.code-block.state :as state]
            [editor.core.views.input :as input]))

(def id #uuid "00000000-0000-4000-8000-0000000000aa")
(def vk {:draft-id id})

(defn- db-with-code []
  (let [db (input/make-draft {} id "one\ntwo")
        o (input/object db vk id)
        [[a _] [b _]] (input/sorted-blocks o)]
    {:db (reduce (fn [db bid] (assoc-in db [::input/drafts id :data :content bid :tag] :code-block)) db [a b])
     :a a :b b}))

(deftest the-syntax-of-the-selected-code-blocks
  (let [{:keys [db a b]} (db-with-code)
        o (input/object db vk id)]
    (is (= :auto (state/selection-syntax o [a 0] [b 1])))
    (let [db (state/set-syntax db vk id :python [a 0] [a 1])
          o (input/object db vk id)]
      (is (= :python (state/selection-syntax o [a 0] [a 1])))
      (is (= :auto (state/selection-syntax o [a 0] [b 1])) "blocks that differ read as auto")
      (is (= :auto (state/selection-syntax o [b 0] [b 1]))))))

(deftest titles-of-the-menu
  (is (= "Python" (state/title-of :python)))
  (is (= "Plain text" (state/title-of :plain-text)))
  (is (= "Auto" (state/title-of :nope))))
