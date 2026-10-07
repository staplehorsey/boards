(ns local.sync.assets-test
  (:require [cljs.test :refer [deftest is]]
            [local.sync.assets :as assets]))

(def id "d8d8e84f-a5cd-4760-8dce-e9210b575115")
(def server "https://boards.example.com")

(deftest upload-urls-change-sides
  (is (= (str "[\"^ \",\"~:src\",\"/assets/" id "\"]")
         (assets/to-server (str "[\"^ \",\"~:src\",\"/local/assets/" id "\"]"))))
  (is (= (str "\"/local/assets/" id ".thumbnail\"") (assets/to-server (str "\"/local/assets/" id ".thumbnail\"")))
      "the library's extras stay")
  (is (= (str "\"/local/assets/" id "\" \"/local/assets/" id "\"")
         (assets/to-local (str "\"/assets/" id "\" \"" server "/assets/" id "\"") server)))
  (is (= (str "\"https://elsewhere.test/assets/" id "\"")
         (assets/to-local (str "\"https://elsewhere.test/assets/" id "\"") server))
      "another host's files aren't ours")
  (is (= (str "\"/local/assets/" id "\"") (assets/to-local (str "\"/local/assets/" id "\"") server))))

(deftest files-a-board-refers-to
  (is (= #{id "0f8fad5b-d9cb-469f-a165-70867728950e"}
         (assets/referenced {:object-type :image :src (str "/local/assets/" id)
                             :attachment {:attachment-id (uuid "0F8FAD5B-D9CB-469F-A165-70867728950E")}
                             :thumb (str "/local/assets/" id ".thumbnail")}))))
