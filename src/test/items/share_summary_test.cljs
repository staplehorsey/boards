(ns items.share-summary-test
  (:require [cljs.test :refer [deftest is]]
            [items.share.state :as state]))

(deftest the-share-button-says-who-can-open-the-item
  (is (= "Current permissions: anyone in workspace can access" (state/permission-summary {:links-allowed? true})))
  (is (= "Current permissions: shared with Design team members"
         (state/permission-summary {:links-allowed? true :team-name "Design" :shares [{:kind "user" :role "editor"}]})))
  (is (= "Current permissions: anyone with a link can comment"
         (state/permission-summary {:links-allowed? true :shares [{:kind "link" :role "viewer"} {:kind "link" :role "commenter"}]})))
  (is (= "Current permissions: anyone in workspace can access"
         (state/permission-summary {:links-allowed? false :shares [{:kind "link" :role "editor"}]}))
      "links don't count while the workspace turned them off")
  (is (= "Current permissions: anyone with a link can edit\n2 pending requests"
         (state/permission-summary {:links-allowed? true :shares [{:kind "link" :role "editor"}] :requests [{} {}]}))))
