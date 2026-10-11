(ns items.icon-test
  (:require [cljs.test :refer [deftest is testing]]
            [icon.state :as icon]
            [items.icon.state :as item-icon]
            [uni.flow :as flow]))

(def ^:private board {:item-type :file :data {:file-type :board}})
(def ^:private doc {:item-type :file :data {:file-type :page}})

(deftest default-icon-per-item-type
  (testing "an item without an icon of its own shows its type's (YSa, read through $W.Ao)"
    (is (= "wx-boards-board-v3" (item-icon/icon-name board)))
    (is (= "wx-boards-doc-v3" (item-icon/icon-name doc)))
    (is (= "wx-boards-folder" (item-icon/icon-name {:item-type :folder})))
    (is (= "wx-boards-folder-tabbed" (item-icon/icon-name {:item-type :multipage})))
    (is (= "wx-trash" (item-icon/icon-name {:item-type :trash})))
    (is (nil? (item-icon/icon-name {:item-type :object}))))
  (testing "its own icon wins"
    (is (= "rocket" (item-icon/icon-name (assoc-in board [:data :icon-name] "rocket")))))
  (testing "the type's color: a board's dark purple, a doc's blue, else silver"
    (is (= :dark-purple (item-icon/item-color board)))
    (is (= :blue (item-icon/item-color doc)))
    (is (= :silver (item-icon/item-color {:item-type :folder})))
    (is (= :red (item-icon/item-color (assoc-in doc [:data :color] :red))))))

(def ^:private index
  #js {"set-index" #js ["1"]
       "sets" #js {"1" #js ["Things" #js ["rocket" "presentation"] #js ["c" "g" "o"]]}
       "tags" #js {"rocket" #js ["rocket"] "launch" #js ["rocket"]}
       "icons" #js {"rocket" #js ["c24-0" "g24-0" "o24-0"] "presentation" #js ["c24-0" "g24-0" "o24-0"]}
       "aliases" #js {"wx-boards-board-v3" "presentation"}
       "group-labels" #js {} "grouped-sets" #js [] "descriptions" #js {}
       "partitions" #js {"o24-0" "/o.json" "g24-0" "/g.json" "c24-0" "/c.json"}})

(deftest the-titlebar-picker-starts-on-the-shown-icon
  ;; Original: VBe's lU, with the icon shown, :fill, 6 recent icons and the title as the search.
  (let [db (icon/init-from-index {} index)
        start #(icon/reset-tool db :icon-picker/item-icon :selected-icon-names [%1] :deco :fill
                                :max-recent-icons 6 :default-search %2)]
    (testing "a title that finds nothing: the shown icon, focused, as the one recent icon"
      (let [db (start "wx-boards-board-v3" "untitled board")]
        (is (= [{:icon-name "wx-boards-board-v3"}] (vec (flow/sub db ::icon/filtered-icons :icon-picker/item-icon))))
        (is (= {:type :icon :id {:icon-name "wx-boards-board-v3"}} (flow/sub db ::icon/focused-item :icon-picker/item-icon)))))
    (testing "a title that finds icons: they are listed"
      (let [db (start "wx-boards-board-v3" "launch")]
        (is (= [{:icon-name "rocket"}] (vec (flow/sub db ::icon/filtered-icons :icon-picker/item-icon))))))))
