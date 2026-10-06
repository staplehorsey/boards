(ns board.timer.state-test
  (:require [board.timer.state :as timer]
            [cljs.test :refer [deftest is testing]]
            [uni.flow :as flow]))

(def ^:private board :board)

(defn- db [] {:items {board {:woc {:items {}}}} :user-id :alice :user {:user-id :alice :data {}}})

(defn- session [db] (flow/sub db ::timer/session board))

(defn- item [db] (flow/sub db ::timer/timer-item board))

(deftest starting-writes-the-boards-timer-item
  (let [s (timer/start-timer (timer/set-setup (db) true) board 120)]
    (testing "a timer item of the board, with the session in it"
      (is (= :timer (:item-type (item s))))
      (is (= board (:parent-id (item s))))
      (is (= 120000 (:total-ms (session s))))
      (is (false? (:paused? (session s)))))
    (testing "the setup is closed"
      (is (false? (:setup? (flow/sub s ::timer/root)))))
    (testing "it is running, with its end time"
      (is (true? (flow/sub s ::timer/running? board)))
      (is (< 119000 (flow/sub s ::timer/remaining-ms board) 120001))
      (is (some? (flow/sub s ::timer/end-time-epoch board))))
    (testing "nothing for no time"
      (is (nil? (item (timer/start-timer (db) board 0)))))))

(deftest pause-resume-stop-and-close
  (let [started (timer/start-timer (db) board 60)
        paused (timer/pause-timer started board)]
    (is (true? (:paused? (session paused))))
    (is (nil? (flow/sub paused ::timer/end-time-epoch board)) "a paused timer has no end")
    (is (<= 59000 (:remaining-ms (session paused)) 60000))
    (let [resumed (timer/resume-timer paused board)]
      (is (false? (:paused? (session resumed))))
      (is (some? (flow/sub resumed ::timer/end-time-epoch board))))
    (let [stopped (timer/stop-timer started board)]
      (is (true? (flow/sub stopped ::timer/stopped? board)))
      (is (= 60000 (:remaining-ms (session stopped))) "stopping leaves the full time")
      (is (false? (boolean (flow/sub stopped ::timer/started? board)))))
    (let [closed (timer/close-timer started board)]
      (is (nil? (session closed)) "a closed timer has no session")
      (is (some? (item closed)) "its item stays, emptied")
      (testing "starting again reuses the item"
        (is (= (:item-id (item closed)) (:item-id (item (timer/start-timer closed board 30)))))))))

(deftest adding-time-is-capped-at-99-59
  (let [started (timer/start-timer (db) board 60)
        more (timer/add-seconds started board 180)]
    (is (< 238000 (:remaining-ms (session more)) 240001))
    (is (= 240000 (:total-ms (session more))))
    (let [capped (timer/add-seconds more board (* 99 60))]
      (is (= 5999000 (:remaining-ms (session capped))))
      (is (= 5999000 (:total-ms (session capped)))))))

(deftest remaining-time-follows-the-session
  (let [at 1000000
        origin (js/Date. at)]
    (is (= 5000 (timer/remaining-ms-at {:time-origin origin :remaining-ms 10000} (+ at 5000))))
    (is (= 0 (timer/remaining-ms-at {:time-origin origin :remaining-ms 10000} (+ at 20000))) "never below zero")
    (is (= 10000 (timer/remaining-ms-at {:time-origin origin :remaining-ms 10000 :paused? true} (+ at 5000))))
    (is (= 10000 (timer/remaining-ms-at {:time-origin origin :remaining-ms 10000 :stopped? true} (+ at 5000))))
    (is (= 0 (timer/remaining-ms-at {:time-origin origin} at)) "no time was set")))

(deftest the-host-and-the-fold
  (let [s (timer/start-timer (db) board 60)
        vk {:file-id board :pane-id :p}]
    (is (true? (flow/sub s ::timer/is-host? board)))
    (testing "folded unless the pane is the focused one"
      (is (true? (flow/sub s ::timer/collapsed? vk))))
    (testing "the first formatting of seconds"
      (is (= 90 (timer/seconds 89600))))))

(deftest finishing-marks-the-item-once
  (let [s (-> (timer/start-timer (db) board 60) (assoc ::timer/root {}))
        done (timer/finish s board)]
    (is (true? (:finished? (session done))))
    (is (= 0 (:remaining-ms (session done))))
    (is (= done (timer/finish done board)) "finishing a finished timer changes nothing")
    (is (true? (flow/sub done ::timer/finished? board)))))

(deftest the-timer-tool
  (let [s (timer/select-timer-tool (db))]
    (is (= :timer (:type (:active-pri-tool s))))
    (is (true? (:setup? (flow/sub s ::timer/root))))
    (is (true? (flow/sub s ::timer/show-presets?)))
    (let [s (timer/set-duration-s s 180)]
      (is (false? (boolean (flow/sub s ::timer/show-presets?))))
      (is (= 180 (flow/sub s ::timer/duration-s)))
      (is (nil? (flow/sub (timer/reset-setup s) ::timer/duration-s))))))
