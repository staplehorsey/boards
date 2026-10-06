(ns items.model-test
  (:require [cljs.test :refer [deftest is]]
            [items.model :as model]))

(deftest block-anchor-matches-reference-links
  ;; The reference's "Copy link to block" gives .../my-title-<page>@<anchor>.
  (let [id #uuid "f3313e3e-a601-457e-b156-f47b7ccff8ed"
        anchor "2bsEvpTYFZsxPkeCPyCERZ7fUDkNtZx2DLQ"]
    (is (= anchor (model/block-anchor id)))
    (is (= id (model/anchor-block-id anchor)))
    (is (nil? (model/anchor-block-id "nope")))))

(deftest short-id-matches-reference-urls
  ;; The reference renders the trash link as /trash-9Rw3f4qpkwvFXgLd8MCpDR.
  (is (= "9Rw3f4qpkwvFXgLd8MCpDR" (model/short-id #uuid "44444444-4444-4444-8444-444444444444")))
  (is (= "trash-9Rw3f4qpkwvFXgLd8MCpDR"
         (model/item-slug {:item-type :trash :item-id #uuid "44444444-4444-4444-8444-444444444444"}))))
