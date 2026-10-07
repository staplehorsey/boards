(ns items.share-summary-test
  (:require [cljs.test :refer [deftest is]]
            [items.share.state :as state]))

(deftest the-share-button-says-who-can-open-the-item
  (is (= "Current permissions: anyone in workspace can access" (state/permission-summary {:links-allowed? true})))
  (is (= "Current permissions: anyone in workspace can access"
         (state/permission-summary {:links-allowed? true :public {:access "disabled"}})))
  (is (= "Current permissions: shared with Design team members"
         (state/permission-summary {:links-allowed? true :team-name "Design" :public {:access "disabled"}})))
  (is (= "Current permissions: anyone with a link can comment"
         (state/permission-summary {:links-allowed? true :team-name "Design" :public {:access "comment"}})))
  (is (= "Current permissions: anyone in workspace can access"
         (state/permission-summary {:links-allowed? false :public {:access "readwrite"}}))
      "public access doesn't count while the workspace turned links off")
  (is (= "Current permissions: anyone with a link can edit\n2 pending requests"
         (state/permission-summary {:links-allowed? true :public {:access "readwrite"} :requests [{} {}]}))))
