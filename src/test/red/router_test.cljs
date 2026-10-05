(ns red.router-test
  (:require [cljs.test :refer [deftest is]]
            [red.router :as router]))

(deftest url->route
  (is (= [:items.routes/->item {:item-slug "my-board-abc123"}] (router/url->route "/my-board-abc123")))
  (is (= [:items.routes/->item-with-workspace-key {:workspace-key "ws" :item-slug "a-b"}] (router/url->route "/ws/a-b")))
  (is (= [:items.routes/->new-item {}] (router/url->route "/new")))
  (is (= [:items.routes/->item {:item-slug "x-1"} {:tab "2"}] (router/url->route "/x-1?tab=2")))
  (is (nil? (router/url->route "/")))
  (is (nil? (router/url->route "/a/b/c"))))

(deftest path-round-trip
  (let [route [:items.routes/->item {:item-slug "x-1"}]]
    (is (= route (router/url->route (router/path route))))))
