(ns onboarding.tour.state
  "Tours: a few cards that walk a person through the app, each tour shown
  once to an account (the tours shown are kept in the user's data, so a
  second browser doesn't show them again). The first tour a person is
  eligible for and hasn't seen starts when a file opens. Original:
  onboarding.tour.state (start-tour, increment-step, finish-tour,
  skip-tour, show-eligible-tour-if-needed, displayed-tour-ids; Fyg, Tyg,
  Kyg, Myg, Nyg, Oyg) with the tours registered in Eyg.

  Like the original, no tour starts in a browser driven by automation
  (navigator.webdriver); tests set localStorage boards.tours=force.

      {::root {:tour-id id :step n}}"
  (:require [account.state.user :as user]
            [uni.flow :as flow]))

(def ^:private seen-path [:onboarding :displayed-tours])

(defonce ^{:doc "{tour-id {:eligible? (fn [db] bool)}}, in registration order. Original: Eyg."}
  tours (atom (array-map)))

(defn register!
  "Adds a tour. Original: the Eyg registrations."
  [tour-id eligible?]
  (swap! tours assoc tour-id {:eligible? eligible?}))

(defn- forced? [] (try (= "force" (js/localStorage.getItem "boards.tours")) (catch :default _ false)))

(defn automated?
  "Original: navigator.webdriver in tth and Qle."
  []
  (and (boolean (some-> js/navigator .-webdriver)) (not (forced?))))

(defn displayed-tour-ids
  "Original: displayed-tour-ids (qwh in the user's data)."
  [db]
  (set (map keyword (keys (get-in db (into [:user :data] seen-path))))))

(flow/reg-sub ::root (fn [db] (::root db)))
(flow/reg-sub ::active-tour-id (fn [root] (:tour-id root)) [::root])
(flow/reg-sub ::current-step (fn [root] (or (:step root) 0)) [::root])

(defn start-tour
  "Original: Kyg."
  [db tour-id]
  (assoc db ::root {:tour-id tour-id :step 0}))

(flow/reg-event ::start-tour start-tour)

(defn show-eligible-tour-if-needed
  "Starts the first tour the person can see and hasn't, and remembers it.
  Original: Tyg (with Fyg)."
  [db]
  (if (or (::root db) (automated?))
    db
    (let [seen (displayed-tour-ids db)
          tour-id (some (fn [[id {:keys [eligible?]}]] (when (and (not (seen id)) (eligible? db)) id)) @tours)]
      (if tour-id
        (-> (user/update-user-data db (conj seen-path (name tour-id)) (.toISOString (js/Date.)))
            (start-tour tour-id))
        db))))

(flow/reg-event ::show-eligible-tour-if-needed show-eligible-tour-if-needed)

(defn tour-ahead?
  "Whether one of these tours is showing or about to (eligible and unseen),
  so the app's own first-run tour (local.tour) gives way to it."
  [db]
  (boolean (or (::root db)
               (and (not (automated?))
                    (let [seen (displayed-tour-ids db)]
                      (some (fn [[id {:keys [eligible?]}]] (and (not (seen id)) (eligible? db))) @tours))))))

(flow/reg-event ::increment-step
                ;; Original: Myg.
                (fn [db] (update-in db [::root :step] inc)))

(flow/reg-event ::finish-tour
                ;; Original: Nyg (the last step's button).
                (fn [db] (dissoc db ::root)))

(flow/reg-event ::skip-tour
                ;; Original: Oyg (Close).
                (fn [db] (dissoc db ::root)))
