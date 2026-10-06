(ns team.workspace-teams-test
  (:require [cljs.test :refer [deftest is]]
            [team.state.workspace-teams :as teams]
            [uni.flow :as flow]))

(def ^:private db
  {:active-workspace-id "w"
   ::teams/teams {"w" {:state :complete :last-update-at 1
                       :teams {:t1 {:team-id :t1 :name "design" :section-id :s1 :member? false}
                               :t2 {:team-id :t2 :name "Admin" :section-id :s2 :private? true :member? false}
                               :t3 {:team-id :t3 :name "Secret" :section-id :s3 :private? true :member? true}
                               :t4 {:team-id :t4 :name "No section"}}}}})

(deftest the-sidebar-shows-the-open-teams-and-the-private-ones-the-user-is-in
  (is (= ["design" "Secret"] (map :name (flow/sub db ::teams/tree-teams)))))

(deftest a-team-is-found-by-its-section
  (is (= :t3 (:team-id (flow/sub db ::teams/section-team :s3))))
  (is (nil? (flow/sub db ::teams/section-team :nope))))

(deftest changes-to-a-team-show-at-once
  (let [db (teams/update-team db :t1 {:icon "star" :color "red"})]
    (is (= {:icon "star" :color "red" :name "design"}
           (select-keys (get-in db [::teams/teams "w" :teams :t1]) [:icon :color :name])))))
