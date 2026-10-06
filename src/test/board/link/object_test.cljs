(ns board.link.object-test
  (:require [board.link.object :as link]
            [cljs.test :refer [deftest is]]))

(def png "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")

(deftest data-uris-are-pictures-of-a-bounded-size
  (is (= png (link/safe-data-uri png link/max-icon-chars)))
  (is (nil? (link/safe-data-uri png 20)) "too long")
  (is (nil? (link/safe-data-uri nil 100)))
  (is (nil? (link/safe-data-uri "https://example.com/x.png" link/max-icon-chars)) "an address is not a data URI")
  (is (nil? (link/safe-data-uri "data:text/html;base64,PHNjcmlwdD4=" link/max-icon-chars)) "not a picture")
  (is (nil? (link/safe-data-uri "data:image/svg+xml;base64,PHN2Zz4=" link/max-icon-chars)) "svg can carry scripts")
  (is (nil? (link/safe-data-uri (str png "\"onload=\"x") link/max-icon-chars)) "no markup after it"))
