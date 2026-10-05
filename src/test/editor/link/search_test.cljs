(ns editor.link.search-test
  (:require [cljs.test :refer [deftest is]]
            [editor.link.search :as search]))

(def ^:private id1 #uuid "11111111-1111-4111-8111-111111111111")
(def ^:private id2 #uuid "22222222-2222-4222-8222-222222222222")

(defn- db []
  {:items {:root {:woc {:items {id1 {:item-id id1 :item-type :file :data {:title "Roadmap"}}}}}
           id1 {:woc {:items {id2 {:item-id id2 :parent-id id1 :item-type :object
                                   :data {:content {#uuid "33333333-3333-4333-8333-333333333333"
                                                    {:tag :p :idx "1" :content ["Launch the roadmap"]}}}}}}}}})

(deftest finds-boards-and-objects
  (set! (.-location js/globalThis) #js {:origin "http://x"})
  (let [r (search/search (db) "roadmap")]
    (is (= [:board :object] (map :kind r)))
    (is (= "Roadmap" (:label (first r)))))
  (is (= [] (search/search (db) "")))
  (is (= [] (search/search (db) "nothing"))))
