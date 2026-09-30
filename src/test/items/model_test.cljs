(ns items.model-test
  (:require [cljs.test :refer [deftest is]]
            [items.model :as model]))

(deftest short-id-matches-reference-urls
  ;; The reference renders the trash link as /trash-9Rw3f4qpkwvFXgLd8MCpDR.
  (is (= "9Rw3f4qpkwvFXgLd8MCpDR" (model/short-id #uuid "44444444-4444-4444-8444-444444444444")))
  (is (= "trash-9Rw3f4qpkwvFXgLd8MCpDR"
         (model/item-slug {:item-type :trash :item-id #uuid "44444444-4444-4444-8444-444444444444"}))))
