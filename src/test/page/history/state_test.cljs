(ns page.history.state-test
  (:require [cljs.test :refer [deftest is testing]]
            [page.history.state :as h]
            [board.history.state :as board-history]
            [uni.flow :as flow]))

(defn- doc [& blocks]
  {:item-id :page :item-type :file
   :data {:file-type :page
          :content (into {} (map-indexed (fn [i [id tag text]]
                                           [id {:tag tag :idx (str (inc i)) :content (if (seq text) [text] [])}]))
                         blocks)}})

(deftest changed-blocks-are-the-new-and-the-altered
  (let [before (doc [:a :title "T"] [:b :p "one"] [:c :p "two"])
        after (doc [:a :title "T"] [:b :p "one!"] [:c :p "two"] [:d :p "new"])]
    (is (= #{:b :d} (h/changed-block-ids before after)))
    (is (= #{:a :b :c :d} (h/changed-block-ids nil after)) "the first change made all of it")
    (is (= #{:c} (h/changed-block-ids (doc [:c :h1 "two"]) (doc [:c :p "two"]))) "a block's kind is a change")))

(def ^:private log
  [{:ktag 1 :type :created :item (doc [:a :title "T"]) :before nil}
   {:ktag 2 :type :updated :item (doc [:a :title "T"] [:b :p "one"]) :before (doc [:a :title "T"])}
   {:ktag 3 :type :updated :item (doc [:a :title "T"] [:b :p "one!"]) :before (doc [:a :title "T"] [:b :p "one"])}])

(defn- db [selected]
  {::board-history/sessions {:pane {:file-id :page :reverse? true :entries log :selected selected}}})

(deftest the-snapshot-is-the-doc-as-the-change-saved-it
  (is (= (:item (nth log 1)) (flow/sub (db 2) ::h/snapshot :pane)))
  (is (nil? (flow/sub (db nil) ::h/snapshot :pane)))
  (testing "a deleted doc is the one before"
    (let [d (assoc-in (db 4) [::board-history/sessions :pane :entries]
                      (conj log {:ktag 4 :type :deleted :item nil :before (:item (peek log))}))]
      (is (= (:item (peek log)) (flow/sub d ::h/snapshot :pane))))))

(deftest what-a-change-altered-is-marked
  (is (= #{:b} (flow/sub (db 3) ::h/changed-block-ids :pane)))
  (is (= #{:b} (flow/sub (db 2) ::h/changed-block-ids :pane)) "the block that change added")
  (is (= #{:a} (flow/sub (db 1) ::h/changed-block-ids :pane))))
