(ns board.debug.state.fake
  "Fake people on a board, for the debug sidebar: users that move objects (the Move tab: some objects
  of the board are split among new users, who drag them about, in step with the clock when it
  animates) and a pointer of someone who is not there (the Multiplayer tab). They are other
  connections' presence (board.multiplayer.state), so everything that shows other people shows them;
  they are not saved, and Reset or leaving the board takes them away.
  Original: board.debug.views.sidebar.move (yqh: split the objects among new users, zqh: move them by
  the clock, Cqh: animate, Eqh: reset, Hqh: the counts; main.js:325010-325115) and
  board.debug.views.sidebar.multiplayer (Oqh: add a fake pointer, Pqh: remove it)."
  (:require [board.multiplayer.moves]
            [board.multiplayer.state :as mp]
            [uni.flow :as flow]))

(defn- file-root [db file-id] (get-in db [::root file-id]))

(flow/reg-sub ::fake-user-ids (fn [db file-id] (vec (:user-ids (file-root db file-id)))))
(flow/reg-sub ::fake-object-ids (fn [db file-id] (set (:object-ids (file-root db file-id)))))
(flow/reg-sub ::animating? (fn [db file-id] (boolean (:animating? (file-root db file-id)))))
(flow/reg-sub ::fake-pointer-count (fn [db file-id] (count (:pointers (file-root db file-id)))))

(defn counts
  "{:users n :objects m} of the fake movements on the board. Original: Hqh."
  [db file-id]
  {:users (count (:user-ids (file-root db file-id)))
   :objects (count (:object-ids (file-root db file-id)))})

(flow/reg-sub ::counts (fn [db file-id] (counts db file-id)))

(defn- connection [user-id] (str "debug-fake-" user-id))

(defn- movable-objects
  "The objects fake users may move: the live, unlocked objects that are not in anything and not a
  connector, that are not being moved by a fake user already. Original: the filter of yqh."
  [db file-id]
  (let [taken (set (:object-ids (file-root db file-id)))]
    (into []
          (filter #(and (= :object (:item-type %)) (not (:deleted %)) (not (get-in % [:data :locked]))
                        (nil? (get-in % [:data :parent-object-id]))
                        (not= :connector (get-in % [:data :object-type]))
                        (not (contains? taken (:item-id %)))))
          (vals (get-in db [:items file-id :woc :items])))))

(defn- show-moving
  "`user-id` moves `ids` by `delta` on the board."
  [db file-id user-id ids delta]
  (mp/set-presence db file-id (connection user-id) user-id
                   {:name "Fake user" :moving {:ids (map str ids) :delta delta}}))

(defn- sync [db] (flow/dispatch-next db :board.multiplayer.moves/sync))

(defn add-fake-movements
  "Splits `object-count` objects of the board, at random, among new users with `per-user` each, who
  start to move them. Original: yqh."
  [db file-id object-count per-user]
  (let [objects (take object-count (shuffle (movable-objects db file-id)))
        groups (partition-all (max 1 per-user) objects)
        db (reduce (fn [db objects]
                     (let [user-id (random-uuid)
                           ids (mapv :item-id objects)
                           delta {:x (- (rand-int 200) 100) :y (- (rand-int 200) 100)}]
                       (-> db
                           (update-in [::root file-id :user-ids] (fnil conj []) user-id)
                           (update-in [::root file-id :object-ids] (fnil into []) ids)
                           (show-moving file-id user-id ids delta))))
                   db groups)]
    (sync db)))

(flow/reg-event ::add-fake-movements add-fake-movements)

(defn- hex-digit
  "The `i`th character of `user-id` as a hex number from 0 to 1. Original: the m of zqh."
  [user-id i]
  (/ (js/parseInt (subs (str user-id) i (inc i)) 16) 16))

(defn- delta-at
  "Where the fake user `user-id` has moved to at `seconds` of the clock: a loop of its own size and
  speed from its id. Original: zqh."
  [user-id seconds]
  (let [m (partial hex-digit user-id)
        q (+ 1.5 (m 0))
        r (* seconds q)
        k (fn [t] (let [mt (m t)] (* (+ r mt) (+ 1 mt) (if (> mt 0.5) 1 -1))))]
    {:x (* (/ 1 q) 100 (m 1) (js/Math.sin (k 2)))
     :y (* (/ 1 q) 100 (m 3) (js/Math.cos (k 4)))}))

(defn update-fake-movements
  "Moves the fake users by the clock. Original: zqh."
  [db file-id]
  (let [seconds (/ (js/performance.now) 1000)
        users (:user-ids (file-root db file-id))
        db (reduce (fn [db user-id]
                     (let [moving (get-in db [::mp/mp file-id (connection user-id) :moving])]
                       (if moving
                         (-> db
                             (assoc-in [::mp/mp file-id (connection user-id) :moving :delta] (delta-at user-id seconds)))
                         db)))
                   db users)]
    (sync db)))

(flow/reg-event ::update-fake-movements update-fake-movements)

(defonce ^:private timers (atom {}))

(defn- stop-timer! [file-id]
  (when-let [t (get @timers file-id)] (js/clearInterval t))
  (swap! timers dissoc file-id))

(defn- start-timer! [file-id]
  (stop-timer! file-id)
  (swap! timers assoc file-id (js/setInterval #(flow/dispatch ::update-fake-movements file-id :quiet) 50)))

(defn toggle-animation
  "Animates the fake movements, or stops. Original: Cqh."
  [db file-id animate?]
  (if animate? (start-timer! file-id) (stop-timer! file-id))
  (assoc-in db [::root file-id :animating?] (boolean animate?)))

(flow/reg-event ::toggle-animation toggle-animation)

(defn clear-fake-movements
  "Ends the fake movements and takes the fake users away. Original: Eqh."
  [db file-id]
  (stop-timer! file-id)
  (let [db (reduce (fn [db user-id] (mp/remove-connection db (connection user-id))) db (:user-ids (file-root db file-id)))]
    (-> db
        (update-in [::root file-id] dissoc :user-ids :object-ids :animating?)
        sync)))

(flow/reg-event ::clear-fake-movements clear-fake-movements)

;; ---------------------------------------------------------------------------
;; Pointers

(defn add-fake-pointer
  "A pointer of someone who is not there, at `pos` of the board. Original: Oqh."
  [db file-id pos]
  (let [user-id (random-uuid)]
    (-> db
        (update-in [::root file-id :pointers] (fnil conj []) user-id)
        (mp/set-presence file-id (connection user-id) user-id {:name "Fake pointer" :pos pos}))))

(defn remove-fake-pointer
  "Takes the last fake pointer away. Original: Pqh."
  [db file-id]
  (if-let [user-id (peek (vec (:pointers (file-root db file-id))))]
    (-> db
        (mp/remove-connection (connection user-id))
        (update-in [::root file-id :pointers] pop))
    db))

(flow/reg-event ::add-fake-pointer add-fake-pointer)
(flow/reg-event ::remove-fake-pointer remove-fake-pointer)
