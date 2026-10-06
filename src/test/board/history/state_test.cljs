(ns board.history.state-test
  (:require [board.history.state :as h]
            [cljs.test :refer [deftest is testing]]))

(defn- obj [id v] {:item-id id :item-type :object :data {:v v}})

(defn- change
  ([ktag time user id v] (change ktag time user id v nil))
  ([ktag time user id v before]
   {:ktag ktag :time time :user-id user :item-id id :type (cond (= v :gone) :deleted before :updated :else :created)
    :item (obj id v) :before before}))

(deftest segments-group-runs-by-one-person
  (let [entries [(change 1 0 :a :x 1) (change 2 30000 :a :x 2) (change 3 200000 :a :x 3) (change 4 210000 :b :y 1)]]
    (is (= [[1 2] [3] [4]] (map :ktags (h/timeline-segments entries))))))

(def ^:private log
  ;; x created (1), updated (2, 4); y created (3); z deleted (5).
  [(change 1 0 :a :x :v1)
   (change 2 1 :a :x :v2 (obj :x :v1))
   (change 3 2 :a :y :v1)
   (change 4 3 :a :x :v3 (obj :x :v2))
   (change 5 4 :a :z :gone (obj :z :zed))])

(def ^:private now {:x (obj :x :v3) :y (obj :y :v1)})

(deftest looking-back-undoes-the-later-changes
  (testing "the earliest later change of each object gives its earlier state"
    (is (= :v2 (get-in (h/snapshot-rev now log 3) [:x :data :v])))
    (is (= :v1 (get-in (h/snapshot-rev now log 1) [:x :data :v]))))
  (testing "an object created later did not exist"
    (is (not (contains? (h/snapshot-rev now log 2) :y))))
  (testing "a deleted one is back"
    (is (= :zed (get-in (h/snapshot-rev now log 4) [:z :data :v]))))
  (testing "nothing later: the board as it is"
    (is (= now (h/snapshot-rev now [] 9)) "no changes")))

(deftest replaying-forward-builds-from-nothing
  (is (= {:x (obj :x :v2)} (h/snapshot-fwd log 2)))
  (is (= #{:x :y} (set (keys (h/snapshot-fwd log 3)))))
  (is (= :v3 (get-in (h/snapshot-fwd log 5) [:x :data :v]))))

(deftest log-pages-and-selection
  (let [db (-> {::h/sessions {:p {:file-id 1 :reverse? true :entries [] :selected nil :more? true :loading? true}}}
               (h/log-page-loaded :p [(change 3 3 :a :x 3) (change 2 2 :a :x 2)]))]
    (is (= [2 3] (map :ktag (get-in db [::h/sessions :p :entries]))))
    (is (= 3 (get-in db [::h/sessions :p :selected])) "the newest change is selected")
    (is (false? (get-in db [::h/sessions :p :more?])) "a short page is the log's start")
    (is (= 2 (get-in (h/select-prev-change db :p) [::h/sessions :p :selected])))
    (is (= 3 (get-in (h/select-next-change db :p) [::h/sessions :p :selected])))
    (is (= 2 (get-in (h/select-first-change db :p) [::h/sessions :p :selected])))
    (is (not (contains? (::h/sessions (h/exit-history-mode db :p)) :p)))))

(deftest replaying-selects-the-first-change
  (let [db (h/log-page-loaded {::h/sessions {:p {:file-id 1 :reverse? false :entries [] :more? true}}}
                              :p [(change 2 2 :a :x 2) (change 3 3 :a :x 3)])]
    (is (= 2 (get-in db [::h/sessions :p :selected])))))

(deftest changes-beyond-the-plans-history-are-restricted
  (let [day (* 24 60 60 1000)]
    (is (true? (h/restricted? {:time 0} 7 (* 8 day))))
    (is (false? (h/restricted? {:time (* 2 day)} 7 (* 8 day))))
    (is (false? (h/restricted? {:time 0} nil (* 800 day))) "unlimited")))
