(ns notifications.model
  "The inbox's list as the page keeps it, without the app: pages of
  notifications from the server added to it, counts, and a notification read or
  unread. The list is at [::root] of the db given: {:notifications [...]
  :total-count :unread-count :has-more? :cursor :loaded?}.")

(def root-key
  "Where the inbox lives in the app db (notifications.state/::root)."
  (keyword "notifications.state" "root"))

(defn ->notification
  "A notification as the server lists it, with its time as a date."
  [n]
  (update n :created #(when (number? %) (js/Date. %))))

(defn counts
  "`db` with the totals a server answer carries."
  [db body]
  (cond-> db
    (contains? body :total-count) (assoc-in [root-key :total-count] (:total-count body))
    (contains? body :unread-count) (assoc-in [root-key :unread-count] (:unread-count body))))

(defn fetched
  "A page of notifications arrived: it replaces the list, or (`cursor`, the
  page after one) is added to it, leaving out those the list has. Original:
  fetch-page-success (OHj)."
  [db body cursor]
  (let [incoming (mapv ->notification (:notifications body))]
    (-> (counts db body)
        (update-in [root-key :notifications]
                   (fn [existing]
                     (if cursor
                       (let [seen (set (map :notification-id existing))]
                         (into (vec existing) (remove #(contains? seen (:notification-id %))) incoming))
                       incoming)))
        (assoc-in [root-key :has-more?] (boolean (:has-more? body)))
        (assoc-in [root-key :cursor] (:cursor body))
        (assoc-in [root-key :loaded?] true))))

(defn mark
  "Notifications `ids` read (`flag` true) or unread, and the unread count
  with them."
  [db ids flag]
  (let [ids (set ids)
        changed (count (filter #(and (contains? ids (:notification-id %)) (not= flag (boolean (:read %))))
                               (get-in db [root-key :notifications])))]
    (-> db
        (update-in [root-key :notifications]
                   (fn [ns] (mapv #(if (contains? ids (:notification-id %)) (assoc % :read flag) %) ns)))
        (update-in [root-key :unread-count] #(max 0 ((if flag - +) (or % 0) changed))))))
