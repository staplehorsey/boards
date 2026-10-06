(ns common.table.pointer-state-test
  (:require [cljs.test :refer [deftest is]]
            [common.table.dims.state :as dims]
            [common.table.pointer.state :as pointer]
            [uni.flow :as flow]))

(deftest the-pointer-is-kept-in-page-coordinates
  (let [db (pointer/set-pointer-page-pos {} {:x 10 :y 20})]
    (is (= {:x 10 :y 20} (flow/sub db ::pointer/pointer-page-pos)))))

(deftest a-resize-is-asked-for-then-let-go
  (let [db (dims/update-resizing {::dims/resizing {:id :t :col-id :c :width 100}} 150 true)]
    (is (= {:to 150 :lock? true} (select-keys (::dims/resizing db) [:to :lock?])))
    (is (nil? (::dims/resizing (dims/stop-resizing (assoc-in db [::dims/resizing :changed?] true)))))))
