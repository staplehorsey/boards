(ns task.state.fields-test
  (:require [cljs.test :refer [deftest is]]
            [task.state.fields :as f]))

(def status (get-in f/default-config [:fields f/status-id]))

(deftest the-default-config-has-the-status-first-then-lead-and-member
  (is (= ["Status" "Lead" "Member"] (map #(get-in % [:label :text]) (f/fields-of f/default-config))))
  (is (= ["Early ideas" "Being written" "Ready to build" "Active" "Done" "Cancelled"]
         (map #(get-in % [:label :text]) (f/options-of status))))
  (is (= [:unstarted :unstarted :unstarted :started :done :done] (map :state (f/options-of status)))))

(deftest a-status-defaults-and-falls-back
  (let [done (uuid "9661fe55-235e-4e9f-b096-64344584cd52")]
    (is (= (:default-value status) (f/field-value {:data {}} status)))
    (is (= done (f/field-value {:data {:fields {f/status-id done}}} status)))
    (is (= (:fallback-value status) (f/field-value {:data {:fields {f/status-id (random-uuid)}}} status)))))

(deftest people-of-a-person-field
  (let [lead (get-in f/default-config [:fields f/lead-id])
        u (random-uuid)]
    (is (= [] (f/people-of {:data {}} lead)))
    (is (= [u] (f/people-of {:data {:fields {f/lead-id u}}} lead)))
    (is (= [u] (f/people-of {:data {:fields {f/lead-id [u]}}} lead)))))
