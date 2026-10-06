(ns notifications.model-test
  (:require [board.comment.model :as comments]
            [cljs.test :refer [deftest is testing]]
            [notifications.model :as state]))

(defn- n [id & {:as m}] (merge {:notification-id id :read false :created 1000} m))

(deftest a-page-of-notifications-replaces-or-adds
  (let [db (state/fetched {} {:notifications [{:notification-id :a :created 3000} {:notification-id :b :created 2000}]
                              :total-count 3 :unread-count 2 :has-more? true :cursor 2000} nil)]
    (is (= [:a :b] (map :notification-id (get-in db [:notifications.state/root :notifications]))))
    (is (= 2 (get-in db [:notifications.state/root :unread-count])))
    (is (true? (get-in db [:notifications.state/root :has-more?])))
    (testing "the next page adds to the list, leaving out those it has"
      (let [db (state/fetched db {:notifications [{:notification-id :b :created 2000} {:notification-id :c :created 1000}]
                                  :total-count 3 :unread-count 2} 2000)]
        (is (= [:a :b :c] (map :notification-id (get-in db [:notifications.state/root :notifications]))))
        (is (false? (get-in db [:notifications.state/root :has-more?])))))))

(deftest reading-and-unreading-keep-the-count
  (let [db {:notifications.state/root {:notifications [(n :a) (n :b :read true)] :unread-count 1}}
        read (state/mark db [:a] true)
        unread (state/mark read [:b] false)]
    (is (= 0 (get-in read [:notifications.state/root :unread-count])))
    (is (= [true true] (map :read (get-in read [:notifications.state/root :notifications]))))
    (is (= 1 (get-in unread [:notifications.state/root :unread-count])))
    (testing "marking what is already so changes nothing"
      (is (= 0 (get-in (state/mark read [:a] true) [:notifications.state/root :unread-count]))))))

(deftest the-composer-says-who-will-be-told
  (is (= "No one will be notified" (comments/notified-text [] 0)))
  (is (= "Ann will be notified" (comments/notified-text ["Ann"] 1)))
  (is (= "Ann and Bob will be notified" (comments/notified-text ["Ann" "Bob"] 2)))
  (is (= "Ann, Bob and Cy will be notified" (comments/notified-text ["Ann" "Bob" "Cy"] 3)))
  (is (= "4 people will be notified" (comments/notified-text ["Ann" "Bob" "Cy" "Di"] 4)))
  (is (= "1 person will be notified" (comments/notified-text [] 1)) "a count when the names aren't known"))

(deftest the-people-told-leave-out-the-user
  (let [me (random-uuid) a (random-uuid) b (random-uuid)]
    (is (= [a b] (comments/notified {:notified-ids [me a]} me [b a])))))

(deftest a-mention-is-a-ref-element
  (let [id (random-uuid)]
    (is (= [:ref {:user-id id} "@Ann"] (comments/mention-node {:kind :user :user-id id :name "Ann"})))
    (is (= [:ref {:team-id id} "@Design"] (comments/mention-node {:kind :team :team-id id :name "Design"})))))
