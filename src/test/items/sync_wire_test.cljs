(ns items.sync-wire-test
  (:require [app.transit :as transit]
            [cljs.test :refer [deftest is testing]]
            [items.sync.wire :as wire]))

(def board-id #uuid "3a794210-7557-47ad-90ea-74531edd5ec3")
(def section-id #uuid "33333333-3333-4333-8333-333333333333")
(def workspace-id #uuid "22222222-2222-4222-8222-222222222222")

(deftest decodes-transit-and-the-servers-plain-json
  (is (= {:name "My boards"} (wire/decode-data "{\"name\":\"My boards\"}")))
  (is (= {:title "Board" :file-type :board} (wire/decode-data (transit/write {:title "Board" :file-type :board}))))
  (is (= {} (wire/decode-data ""))))

(deftest round-trips-an-item
  (let [item {:item-id board-id :parent-id section-id :item-type :file :stag 0
              :data {:title "Roadmap" :file-type :board :order [1]}}
        w (wire/item->wire item)]
    (is (= "Roadmap" (aget w "title")))
    (is (= "file" (aget w "item-type")))
    (is (false? (aget w "deleted")))
    (aset w "stag" 7)
    (aset w "created" "2026-10-05T04:41:39.745869Z")
    (let [back (wire/wire->item w workspace-id :readwrite)]
      (is (= (:data item) (:data back)))
      (is (= [board-id section-id :file 7 :readwrite true]
             ((juxt :item-id :parent-id :item-type :stag :access :owned?) back)))
      (testing "server timestamps (microseconds) read as DateTime"
        (is (= "2026-10-05T04:41:39.745Z" (transit/format-date-time (:created back))))))))

(deftest deleted-items-and-objects
  (let [w #js {"item-id" (str board-id) "parent-id" (str section-id) "item-type" "object"
               "data" (transit/write {:object-type :simple-note}) "stag" 3 "deleted" "2026-10-05T04:41:39Z"}
        item (wire/wire->item w workspace-id :read)]
    (is (some? (:deleted item)))
    (is (nil? (:access item)) "objects take their board's access")))

(deftest same-content-compares-what-is-written
  (let [data {:title "x"}
        a {:item-id board-id :parent-id section-id :item-type :file :data data}]
    (is (wire/same-content? a (assoc a :stag 9 :access :readwrite)))
    (is (not (wire/same-content? a (assoc a :data {:title "x"}))) "data is compared by identity")
    (is (not (wire/same-content? a (assoc a :deleted true))))
    (is (not (wire/same-content? a nil)))))

(deftest a-file-carries-the-servers-last-write
  (let [w (wire/item->wire {:item-id board-id :parent-id section-id :item-type :file :data {:title "Roadmap"}})
        user #uuid "44444444-4444-4444-8444-444444444444"]
    (aset w "updated" "2026-10-06T10:00:00.123456Z")
    (let [back (wire/wire->item w workspace-id :readwrite)]
      (is (= "2026-10-06T10:00:00.123Z" (transit/format-date-time (get-in back [:data :updated]))))
      (is (nil? (get-in back [:data :updated-by]))))
    (aset w "updated-by" (str user))
    (is (= user (get-in (wire/wire->item w workspace-id :readwrite) [:data :updated-by])))
    (testing "an object carries neither"
      (aset w "item-type" "object")
      (is (nil? (get-in (wire/wire->item w workspace-id :readwrite) [:data :updated]))))))
