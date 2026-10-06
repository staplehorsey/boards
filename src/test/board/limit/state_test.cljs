(ns board.limit.state-test
  (:require [board.limit.state :as limit]
            [board.limit.views :as views]
            [cljs.test :refer [deftest is]]
            [uni.flow :as flow]))

(def ^:private board-id #uuid "11111111-1111-4111-8111-111111111111")

(defn- db [n]
  {:workspace-id :w
   :items {:w {:woc {:items {board-id {:item-id board-id :parent-id :w :item-type :file :data {:file-type :board}}}}}
           board-id {:woc {:items (into {} (for [i (range n)
                                                 :let [id (random-uuid)]]
                                             [id {:item-id id :parent-id board-id :item-type :object
                                                  :deleted (when (zero? (mod i 100)) "2026-01-01T00:00:00.000Z")}]))}}}
   :item-ids {board-id {:parent-id :w}}})

(deftest warns-above-9500-items-counting-live-ones
  (is (= 99 (flow/sub (db 100) ::limit/item-count board-id)))
  (is (false? (boolean (flow/sub (db 9550) ::limit/show-limit-callout? board-id))))
  (is (true? (boolean (flow/sub (db 9700) ::limit/show-limit-callout? board-id)))))

(deftest dismissing-hides-it-for-thirty-days
  (let [shown (db 9800)
        dismissed (limit/dismiss-callout shown board-id)]
    (is (true? (boolean (flow/sub shown ::limit/show-limit-callout? board-id))))
    (is (false? (boolean (flow/sub dismissed ::limit/show-limit-callout? board-id))))
    (is (true? (boolean (flow/sub (limit/reset-dismissed-timestamp dismissed board-id) ::limit/show-limit-callout? board-id))))))

(deftest counts-are-shown-as-the-original-writes-them
  (is (= ["0" "950" "1k" "1.2k" "10k" "12.4k"] (map views/compact-count [0 950 1000 1234 10000 12400]))))
