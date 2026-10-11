(ns local.boards-file-test
  (:require [cljs.test :refer [deftest is async]]
            [clojure.string :as str]
            [local.boards-file :as boards-file]))

(def board-id #uuid "3a794210-7557-47ad-90ea-74531edd5ec3")
(def sticky-id #uuid "a8d8e84f-a5cd-4760-8dce-e9210b575115")
(def shape-id #uuid "b8d8e84f-a5cd-4760-8dce-e9210b575115")
(def connector-id #uuid "c8d8e84f-a5cd-4760-8dce-e9210b575115")
(def asset-id "d8d8e84f-a5cd-4760-8dce-e9210b575115")
(def section-id #uuid "33333333-3333-4333-8333-333333333333")
(def user-id #uuid "11111111-1111-4111-8111-111111111111")

(def items
  [{:item-id board-id :parent-id section-id :item-type :file
    :data {:title "Plan" :file-type :board :order [1]}}
   {:item-id sticky-id :parent-id board-id :item-type :object
    :data {:object-type :simple-note :follower-ids #{user-id} :content {"x" ["Hello ✓"]}}}
   {:item-id shape-id :parent-id board-id :item-type :object
    :data {:object-type :image :src (str "/local/assets/" asset-id)}}
   {:item-id connector-id :parent-id board-id :item-type :object
    :data {:object-type :connector :from {:object-id sticky-id} :to {:object-id shape-id}}}])

(deftest crc32-matches-the-standard
  (is (= 0xCBF43926 (boards-file/crc32 (.encode (js/TextEncoder.) "123456789")))))

(deftest round-trips-items-and-assets
  (async done
    (let [bytes (js/Uint8Array.from (clj->js (range 256)))
          big (.encode (js/TextEncoder.) (apply str (repeat 2000 "boards ")))]
      (-> (boards-file/encode {:manifest {:scope "board" :title "Plan"}
                               :items items
                               :assets [{:id asset-id :type "image/png" :bytes bytes}
                                        {:id (str asset-id ".thumbnail") :type "text/plain" :bytes big}]})
          (.then (fn [file]
                   (is (boards-file/zip? file))
                   (boards-file/decode file)))
          (.then (fn [{:keys [manifest assets] :as decoded}]
                   (is (= "boards/1" (:format manifest)))
                   (is (= "board" (:scope manifest)))
                   (is (= items (:items decoded)))
                   (is (= [asset-id (str asset-id ".thumbnail")] (map :id assets)))
                   (is (= (vec bytes) (vec (:bytes (first assets)))))
                   (is (= (vec big) (vec (:bytes (second assets)))))))
          (.catch #(is false (str %)))
          (.finally done)))))

(deftest old-json-backups-are-not-read
  (async done
    (-> (boards-file/decode (.encode (js/TextEncoder.) (js/JSON.stringify #js {:format "boards-backup-v1" :document #js {:data "[]"} :assets #js []})))
        (.then #(is false "decoded"))
        (.catch #(is (= "Not a .boards file" (.-message %))))
        (.finally done))))

(deftest remap-makes-copies
  (let [{:keys [items assets roots]} (boards-file/remap items [{:id asset-id :type "image/png"}])
        by-type (group-by #(get-in % [:data :object-type]) items)
        new-sticky (:item-id (first (by-type :simple-note)))
        new-image (first (by-type :image))
        connector (first (by-type :connector))]
    (is (= 1 (count roots)))
    (is (not= board-id (:item-id (first roots))))
    (is (= section-id (:parent-id (first roots))) "parents outside the file are kept")
    (is (every? #(= (:item-id (first roots)) (:parent-id %)) (rest items)))
    (is (= new-sticky (get-in connector [:data :from :object-id])))
    (is (= (:item-id new-image) (get-in connector [:data :to :object-id])))
    (is (not= asset-id (:id (first assets))))
    (is (str/ends-with? (get-in new-image [:data :src]) (:id (first assets))))
    (is (= #{user-id} (get-in (first (by-type :simple-note)) [:data :follower-ids])) "other ids are kept")))

(deftest server-asset-urls-become-local
  (let [image {:item-id shape-id :parent-id board-id :item-type :object
               :data {:object-type :image :src (str "https://boards.example.com/assets/" asset-id)
                      :thumb (str "/assets/" asset-id ".thumbnail") :link "https://example.com/assets/other"}}
        [out] (boards-file/local-asset-urls [image] [{:id asset-id} {:id (str asset-id ".thumbnail")}])]
    (is (= (str "/local/assets/" asset-id) (get-in out [:data :src])))
    (is (= (str "/local/assets/" asset-id ".thumbnail") (get-in out [:data :thumb])))
    (is (= "https://example.com/assets/other" (get-in out [:data :link])))))

(deftest content-items-skips-library-and-trash
  (let [trashed {:item-id #uuid "e8d8e84f-a5cd-4760-8dce-e9210b575115" :parent-id section-id :item-type :file
                 :data {:removed true}}
        child {:item-id #uuid "f8d8e84f-a5cd-4760-8dce-e9210b575115" :parent-id (:item-id trashed) :item-type :object :data {}}]
    (is (= items (boards-file/content-items (into [{:item-id section-id :item-type :section}] (concat items [trashed child])))))))

(deftest file-names
  (is (= "Plan A.boards" (boards-file/file-name "Plan/A")))
  (is (= "Boards.boards" (boards-file/file-name ""))))
