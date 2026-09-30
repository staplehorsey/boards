(ns uni.flow
  "Event and subscription runtime, ported from the original `uni.flow`.

  Events are pure functions of the app database:

      (reg-event ::zoom-in (fn [db] (update db ::zoom * 2)))
      (dispatch ::zoom-in)          ; queued, flushed on the next tick
      (dispatch-sync ::zoom-in)     ; queued, then flushed immediately

  A handler can queue follow-up events by returning a db built with
  `dispatch-next` (and the timed variants). They run after the current flush,
  so every handler stays a pure db -> db function.

  Subscriptions are pure functions too, and can be computed from any db value
  with `sub` (used inside handlers). Components use `<sub`, which is reactive
  and backed by re-frame's subscription cache."
  (:require [goog.async.nextTick]
            [re-frame.db :as rf.db]
            [re-frame.registrar :as rf.registrar]
            [re-frame.subs :as rf.subs]
            [reagent.ratom :as ratom]))

(def app-db rf.db/app-db)

;; ---------------------------------------------------------------------------
;; Registry

(defonce ^:private event-handlers (atom {}))
(defonce ^:private sub-handlers (atom {}))
(defonce ^:private sub-deps (atom {}))

(defn- tag-fn
  "Handlers carry their id as metadata so a function value can be traced back
  to its registered name (the parity probe relies on this)."
  [f id]
  (specify! f IMeta (-meta [_] {::id id})))

(defn handler-id [event]
  (if (keyword? event) event (::id (meta event))))

(defn reg-event [id f]
  (tag-fn f id)
  (swap! event-handlers assoc id f)
  id)

(defn- resolve-handler [event]
  (if (keyword? event)
    (or (get @event-handlers event)
        (js/console.warn "Event handler is not registered:" event))
    event))

;; ---------------------------------------------------------------------------
;; Queue

(defonce ^:private queue (atom []))
(defonce ^:private after-flush (atom []))
(defonce ^:private flush-scheduled? (atom false))
(def ^:private flushing? false)
(def ^:dynamic *current-event* nil)

(defonce ^{:doc "Called with every dispatched event id (the parity probe listens here)."}
  dispatch-listeners (atom []))

(declare flush!)

(defn- schedule-flush! []
  (when-not @flush-scheduled?
    (reset! flush-scheduled? true)
    (goog.async.nextTick (fn [] (reset! flush-scheduled? false) (flush!)))))

(defn dispatch
  "Queues `event` (a registered id or a handler fn) with `args`."
  [event & args]
  (when-let [handler (resolve-handler event)]
    (doseq [listen @dispatch-listeners] (listen (handler-id handler)))
    (schedule-flush!)
    (swap! queue conj [handler args])
    nil))

(defn- run-handler
  "Applies one queued event. A trailing :quiet argument suppresses logging in
  the original and is not passed on."
  [db [handler args]]
  (let [args (if (= :quiet (last args)) (butlast args) args)]
    (binding [*current-event* handler]
      (let [result (apply handler db args)]
        (if (some? result)
          result
          (do (js/console.error (str (handler-id handler) ": Event handler returned nil db"))
              db))))))

(defonce ^:private timers (atom {}))

(defn- start-timer! [[handler args opts]]
  (let [id (handler-id handler)
        run #(dispatch handler (vec args))]
    (cond
      (:delayed opts)
      (js/setTimeout #(apply dispatch handler args) (:delayed opts))

      (:debounced opts)
      (do (swap! timers update id (fn [t] (some-> t js/clearTimeout) nil))
          (swap! timers assoc id (js/setTimeout #(apply dispatch handler args) (:debounced opts))))

      (:interval opts)
      (do (swap! timers update [:interval id] (fn [t] (some-> t js/clearInterval) nil))
          (swap! timers assoc [:interval id] (js/setInterval #(apply dispatch handler args) (:interval opts))))

      :else (run))))

(defn- take-next-events
  "Moves events queued via `dispatch-next` out of the db. Immediate ones are
  appended to the queue; timed ones start their timers."
  [db]
  (if-let [pending (seq (::dispatch-next db))]
    (do (doseq [[handler args opts :as entry] pending]
          (if opts
            (start-timer! entry)
            (do (swap! queue conj [handler args])
                (schedule-flush!))))
        (dissoc db ::dispatch-next))
    db))

(defn flush! []
  (if flushing?
    (js/console.error "Cannot flush the event queue from within an event handler")
    (do
      (set! flushing? true)
      (try
        (when-let [events (seq @queue)]
          (reset! queue [])
          (doseq [event events] (swap! app-db run-handler event))
          (swap! app-db take-next-events))
        (when-let [callbacks (seq @after-flush)]
          (reset! after-flush [])
          (doseq [f callbacks] (f)))
        (finally (set! flushing? false)))
      ;; Events queued by dispatch-next during this flush.
      (when (seq @queue) (flush!))))
  nil)

(defn dispatch-sync [event & args]
  (apply dispatch event args)
  (flush!))

(defn on-after-flush
  "Runs `f` once, after the next flush completes (for DOM side effects)."
  [f]
  (schedule-flush!)
  (swap! after-flush conj f)
  nil)

(defn- queue-next [db event args opts]
  (if-let [handler (resolve-handler event)]
    (update db ::dispatch-next (fnil conj []) [handler args opts])
    db))

(defn dispatch-next
  "Returns db with `event` queued to run after the current flush."
  [db event & args]
  (queue-next db event args nil))

(defn dispatch-delayed [db ms event & args]
  (queue-next db event args {:delayed ms}))

(defn dispatch-debounced [db ms event & args]
  (queue-next db event args {:debounced ms}))

(defn dispatch-interval [db ms event & args]
  (queue-next db event args {:interval ms}))

;; ---------------------------------------------------------------------------
;; Subscriptions
;;
;; (reg-sub id f)              f is (fn [db & args])
;; (reg-sub id f deps)         deps is (fn [& args] spec); f is (fn [resolved & args])
;;
;; A deps spec is resolved recursively:
;;   [sub-id & args]                     value of that subscription
;;   [::when-sub test then]              then, only if test is truthy
;;   [::when-not-sub test then]
;;   [::and-sub & specs] [::or-sub & specs]
;;   [::lift f spec]                     (f resolved)
;;   other vectors / maps                resolved element-wise

(declare resolve-deps)

(defn- sub-op [value-of op args]
  (case op
    ::when-sub (let [[test then] args] (when (value-of test) (value-of then)))
    ::when-not-sub (let [[test then] args] (when-not (value-of test) (value-of then)))
    ::and-sub (reduce (fn [_ spec] (let [v (value-of spec)] (if v v (reduced v)))) nil args)
    ::or-sub (reduce (fn [_ spec] (let [v (value-of spec)] (if v (reduced v) v))) nil args)
    ::lift (let [[f spec] args] (f (value-of spec)))
    nil))

(def ^:private sub-ops #{::when-sub ::when-not-sub ::and-sub ::or-sub ::lift})

(defn- resolve-deps [compute spec]
  (let [value-of (partial resolve-deps compute)]
    (cond
      (and (vector? spec) (keyword? (first spec)) (contains? @sub-handlers (first spec)))
      (compute (first spec) (rest spec))

      (and (vector? spec) (contains? sub-ops (first spec)))
      (sub-op value-of (first spec) (rest spec))

      (vector? spec) (mapv value-of spec)
      (map? spec) (update-vals spec value-of)
      (satisfies? IDeref spec) @spec
      :else spec)))

(defn- compute-sub
  "Computes subscription `id` against a plain db value."
  [db id args]
  (let [f (get @sub-handlers id)
        deps (get @sub-deps id)
        input (if deps (resolve-deps #(compute-sub db %1 %2) (apply deps args)) db)]
    (apply f input args)))

(defn sub
  "Value of subscription `id` computed from `db` (non-reactive; for handlers)."
  [db id & args]
  (if (contains? @sub-handlers id)
    (compute-sub db id args)
    (js/console.error "Subscription is not registered:" id)))

(defn reg-sub
  ([id f] (reg-sub id f nil))
  ([id f deps]
   (tag-fn f id)
   (swap! sub-handlers assoc id f)
   (if deps (swap! sub-deps assoc id deps) (swap! sub-deps dissoc id))
   (rf.subs/clear-subscription-cache!)
   (rf.registrar/register-handler
    :sub id
    (fn [db-atom [_ & args]]
      (ratom/make-reaction
       (fn []
         (let [input (if deps
                       (resolve-deps (fn [dep-id dep-args] @(rf.subs/subscribe (into [dep-id] dep-args)))
                                     (apply deps args))
                       @db-atom)]
           (apply f input args))))))
   id))

(defn subscribe
  "Reactive subscription (a reaction), cached by re-frame."
  [id & args]
  (rf.subs/subscribe (into [id] args)))

(defn <sub
  "Dereferenced reactive subscription, for use inside components."
  [id & args]
  (some-> (apply subscribe id args) deref))

;; Base subscriptions used as dependencies throughout the app.
(reg-sub ::app-db identity)
(reg-sub ::get-path
         (fn [parent & path] (get parent (last path)))
         (fn [& path]
           (if-let [parent-path (seq (butlast path))]
             (into [::get-path] parent-path)
             [::app-db])))
