(ns notifications.preference-test
  (:require [cljs.test :refer [deftest is testing]]
            [notifications.preference :as p]
            [settings.prefs.notifs.views.state :as state]))

(deftest the-defaults-follow-the-original
  (is (= #{::p/comment ::p/mention ::p/daily-digest ::p/file-invite ::p/file-access-request ::p/role-request
           ::p/new-domain-member}
         (set (filter #(p/enabled? :email % {}) p/types))))
  (testing "Slack gets everything but the digest by default"
    (is (= (disj p/types ::p/daily-digest) (set (filter #(p/enabled? :slack % {}) p/types))))))

(deftest settings-and-channels
  (let [data {:notifications {:settings {:email {::p/assigned true ::p/mention false ::p/reaction true}}}}]
    (is (p/enabled? :email ::p/assigned data))
    (is (not (p/enabled? :email ::p/mention data)))
    (is (p/enabled? :email ::p/reaction data))
    (is (p/enabled? :email ::p/comment data)))
  (testing "a channel turned off turns every type off"
    (let [data {:notifications {:channels {:email false} :settings {:email {::p/assigned true}}}}]
      (is (not-any? #(p/enabled? :email % data) p/types))
      (is (= {:email false :slack false} (state/enabled-notification-channels data false))))))

(deftest the-older-settings-count-until-a-type-is-set
  (let [data {:email-marketing {:frequency :urgent :daily-digest false :notify-domain-join false}}]
    (is (not (p/enabled? :email ::p/comment data)))
    (is (p/enabled? :email ::p/mention data))
    (is (not (p/enabled? :email ::p/daily-digest data)))
    (is (not (p/enabled? :email ::p/new-domain-member data)))
    (is (p/enabled? :email ::p/comment (assoc-in data [:notifications :settings :email ::p/comment] true)))))

(deftest unknown-channels-and-types-throw
  (is (thrown? js/Error (p/enabled? :fax ::p/comment {})))
  (is (thrown? js/Error (p/enabled? :email :nope {}))))
