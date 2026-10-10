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

(defn db-now
  "The app db as it is now, read without making the component rendering
  (or the reaction running) depend on it: `@app-db` in a render runs the
  component again after every change of the db. Original: the sub-now
  helper (N2a), which reads Vr with the reactive context unbound."
  []
  (binding [ratom/*ratom-context* nil] @app-db))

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

(defn reg-event
  "Registers `f` (fn [db & args] db) as event `id`. Returns `f`, so a
  handler can be defined and registered in one form and called directly."
  [id f]
  (tag-fn f id)
  (swap! event-handlers assoc id f)
  f)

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

(defn apply-event
  "Applies `event` (a registered id or a handler fn) with `args` to `db` now,
  inside the running handler."
  [db event & args]
  (if-let [handler (resolve-handler event)]
    (or (apply handler db args) db)
    db))

(defn call-event
  "Applies `event` to `db` now, inside the running handler, and traces it
  as a dispatched event. Original: the V call of an event handler's body."
  [db event & args]
  (when-let [handler (resolve-handler event)]
    (doseq [listen @dispatch-listeners] (listen (handler-id handler))))
  (apply apply-event db event args))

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

      :else (run))))

(defn debounce-dispatch!
  "Dispatches `event` after `ms` without further calls, from outside event
  handlers (e.g. a subscription that schedules a recalculation)."
  [ms event & args]
  (when-let [handler (resolve-handler event)]
    (start-timer! [handler args {:debounced ms}])))

(defn cancel-debounced!
  "Drops `event`'s pending debounced dispatch, if any."
  [event]
  (when-let [handler (resolve-handler event)]
    (swap! timers update (handler-id handler) (fn [t] (some-> t js/clearTimeout) nil))))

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

(defn flush-pending!
  "Applies the queued events now unless a flush is running: for an input
  handler that reads the db, so it sees what the inputs before it did (a
  second Escape pressed before the first one's events ran)."
  []
  (when (and (not flushing?) (seq @queue)) (flush!)))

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

;; ---------------------------------------------------------------------------
;; Subscriptions
;;
;; (reg-sub id f)              f is (fn [db & args])
;; (reg-sub id f deps)         f is (fn [resolved & args]); deps is a spec, or
;;                             (fn [& args] spec) when it depends on the args
;;
;; A spec is resolved recursively against the db:
;;   [sub & args]                        value of that subscription; args are specs too,
;;                                       so [::item [::active-item-id]] chains subs
;;   [::when-sub test then]              then, only if test is truthy
;;   [::when-not-sub test then]
;;   [::and-sub & specs] [::or-sub & specs]
;;   [::lift f spec]                     (f resolved)
;;   other vectors / maps                resolved element-wise
;; A sub is named by its id or by its handler function.

(defn- sub-id [sub]
  (cond
    (keyword? sub) (when (contains? @sub-handlers sub) sub)
    (fn? sub) (let [id (::id (meta sub))] (when (contains? @sub-handlers id) id))))

(defn- sub-op [value-of op args]
  (case op
    ::when-sub (let [[test then] args] (when (value-of test) (value-of then)))
    ::when-not-sub (let [[test then] args] (when-not (value-of test) (value-of then)))
    ::and-sub (reduce (fn [_ spec] (let [v (value-of spec)] (if v v (reduced v)))) nil args)
    ::or-sub (reduce (fn [_ spec] (let [v (value-of spec)] (if v (reduced v) v))) nil args)
    ::lift (let [[f spec] args] (f (value-of spec)))))

(def ^:private sub-ops #{::when-sub ::when-not-sub ::and-sub ::or-sub ::lift})

(defn- resolve-deps
  "Resolves `spec`, computing subscriptions with `compute` (fn [id args])."
  [compute spec]
  (let [value-of (partial resolve-deps compute)]
    (cond
      (and (vector? spec) (sub-id (first spec)))
      (compute (sub-id (first spec)) (mapv value-of (rest spec)))

      (and (vector? spec) (contains? sub-ops (first spec)))
      (sub-op value-of (first spec) (rest spec))

      ;; A namespaced keyword at the head of a spec is meant to be a subscription;
      ;; flag unported ones instead of silently treating the spec as data.
      (and ^boolean goog.DEBUG (vector? spec) (qualified-keyword? (first spec)))
      (do (js/console.warn "Subscription is not registered:" (first spec)) nil)

      (vector? spec) (mapv value-of spec)
      (map? spec) (update-vals spec value-of)
      (satisfies? IDeref spec) @spec
      :else spec)))

(defn- deps-spec [deps args]
  (if (fn? deps) (apply deps args) deps))

(defn- compute-sub
  "Computes subscription `id` against a plain db value."
  [db id args]
  (let [f (get @sub-handlers id)
        deps (get @sub-deps id)
        input (if deps (resolve-deps #(compute-sub db %1 %2) (deps-spec deps args)) db)]
    (apply f input args)))

(defn sub
  "Value of subscription `id` (or its handler fn) computed from `db`.
  Non-reactive; this is what event handlers use."
  [db id & args]
  (if-let [id (sub-id id)]
    (compute-sub db id args)
    (js/console.error "Subscription is not registered:" id)))

(defn sub-cached
  "Like sub, but when a view holds the subscription (it has a live,
  computed reaction), its current value, without computing it again.
  Original: M2a, which a move's snapping (u4c) reads the snap points with:
  they don't change while the objects move, and working them out on every
  pointer move is what would make the move slow."
  [db id & args]
  (if-let [id* (sub-id id)]
    (let [^js r (rf.subs/cache-lookup (into [id*] args) [])]
      (if (and r (not (.-dirty? r)))
        (.-state r)
        (compute-sub db id* args)))
    (js/console.error "Subscription is not registered:" id)))

(defn- reg-sub* [id f deps]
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
                                    (deps-spec deps args))
                      @db-atom)]
          (apply f input args))))))
  f)

(defn reg-sub
  ([id f] (reg-sub id f nil))
  ([id f deps]
   ;; A keyword handler reads its input: (:k input), never (:k input arg),
   ;; where the extra arg would become get's not-found value.
   (reg-sub* id (if (keyword? f) (fn [input & _] (f input)) f) deps)))

(defn reg-memo-sub
  "Registers a subscription of the whole db, `(f db & args)`, that is only
  computed again when something it reads has changed: `(key-fn db & args)`
  returns the values it depends on, compared with identical? or, failing
  that, =.
  A plain db subscription runs after every change of the db, which is
  too often for one that scans the board."
  [id key-fn f]
  (let [cache (atom {})]
    (reg-sub id (fn [db & args]
                  (let [k (apply key-fn db args)
                        {old-key :key old-value :value :as entry} (get @cache args)]
                    (if (and entry (= (count old-key) (count k)) (every? true? (map #(or (identical? %1 %2) (= %1 %2)) old-key k)))
                      old-value
                      (let [v (apply f db args)]
                        (swap! cache assoc args {:key k :value v})
                        v)))))))

(defn subscribe
  "Reactive subscription (a reaction), cached by re-frame."
  [id & args]
  (when-let [id (sub-id id)]
    (rf.subs/subscribe (into [id] args))))

(defn <sub
  "Dereferenced reactive subscription, for use inside components."
  [id & args]
  (some-> (apply subscribe id args) deref))

;; Multi-subscriptions: a subscription whose inputs other modules contribute.
;;
;;   (reg-multi-sub ::force-hide-navbar? (fn [inputs] (some boolean (vals inputs))))
;;   (reg-multi-sub-input ::force-hide-navbar? ::presenting? [::presenting?])
;;
;; The handler receives a map of input key -> resolved value, merged over the
;; optional base deps.

(defonce ^:private multi-sub-inputs (atom {}))

(defn reg-multi-sub
  ([id f] (reg-multi-sub id f nil))
  ([id f base-deps]
   (swap! multi-sub-inputs assoc id {})
   (reg-sub id f
            (fn [& args]
              (merge (when base-deps (deps-spec base-deps args))
                     (update-vals (get @multi-sub-inputs id) #(deps-spec % args)))))))

(defn reg-multi-sub-input [sub key spec]
  (when-let [id (sub-id sub)]
    (if (contains? @multi-sub-inputs id)
      (swap! multi-sub-inputs assoc-in [id key] spec)
      (js/console.error "Cannot register input" key "for subscription" id
                        ". The subscription must be registered using reg-multi-sub first."))))

;; Base subscriptions used as dependencies throughout the app.
(reg-sub ::app-db identity)
(reg-sub ::get-path
         (fn [parent & path] (get parent (last path)))
         (fn [& path]
           (if-let [parent-path (seq (butlast path))]
             (into [::get-path] parent-path)
             [::app-db])))
