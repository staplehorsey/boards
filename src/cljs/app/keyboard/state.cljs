(ns app.keyboard.state
  "Keyboard modes: which shortcut sets are active, per pane. A mode is
  entered with its options and reference counted, so nested components can
  enter the same mode. Original: vV/wV (main.js:234485-234499)."
  (:require [app.api]
            [app.pane.layout.state]
            [board.input.state]
            [red.keyboard :as keyboard]
            [red.platform :as platform]
            [uni.flow :as flow]))

(defn- pane-id [opts] (get-in opts [:viewport-key :pane-id]))

(defn enter-mode
  "`modes` is {mode-key opts}."
  [db modes]
  (reduce-kv (fn [db mode opts]
               (-> db
                   (assoc-in [::root :modes (pane-id opts) mode] opts)
                   (update-in [::root :mode-refs (pane-id opts) mode] (fnil inc 0))))
             db modes))

(defn leave-mode [db modes]
  (reduce-kv (fn [db mode opts]
               (let [p (pane-id opts)
                     refs (dec (get-in db [::root :mode-refs p mode] 0))]
                 (if (pos? refs)
                   (assoc-in db [::root :mode-refs p mode] refs)
                   (-> db
                       (update-in [::root :mode-refs p] dissoc mode)
                       (update-in [::root :modes p] dissoc mode)))))
             db modes))

(flow/reg-event ::enter-mode enter-mode)
(flow/reg-event ::leave-mode leave-mode)
(flow/reg-sub ::modes (fn [db pane-id] (get-in db [::root :modes pane-id])))

;; ---------------------------------------------------------------------------
;; Shortcuts of a mode

(defmulti mode-shortcuts
  "{:props {…} :shortcuts [{:shortcut \"n\" :title … :when pred :handler h} …]}
  for keyboard mode `mode` entered with `context`. A handler is an event vector
  (dispatched) or (fn [context event]); truthy results consume the key.
  Original: xV."
  (fn [mode _context] mode))
(defmethod mode-shortcuts :default [_ _] nil)

(defmulti kb-pred
  "Whether predicate `pred` (a :when value) holds for a mode's context. Methods
  read subscriptions with <sub so bindings follow their changes.
  Original: the kb-pred registry (r8d)."
  (fn [pred _context] pred))
(defmethod kb-pred :default [pred _]
  (js/console.warn "Unknown keyboard predicate" (str pred))
  false)
(defmethod kb-pred :kb-pred/logged-in [_ _] (flow/<sub :app.api/logged-in?))
(defmethod kb-pred :kb-pred/ipad [_ _] platform/ios?)
(defmethod kb-pred :kb-pred/input-active [_ _] (flow/<sub :board.input.state/input-active?))

(defn holds?
  "Whether a :when predicate holds for `context`. Original: s8d."
  [pred context]
  (cond
    (nil? pred) true
    (fn? pred) (pred context)
    (keyword? pred) (boolean (kb-pred pred context))
    (= :and (first pred)) (every? #(holds? % context) (rest pred))
    (= :or (first pred)) (boolean (some #(holds? % context) (rest pred)))
    (= :not (first pred)) (not (holds? (second pred) context))
    :else (throw (ex-info "Unsupported keyboard predicate" {:pred pred}))))

(defn shortcuts
  "The active shortcuts of `mode`, with the mode's props merged in. Original: q8d."
  [mode context]
  (let [{:keys [props shortcuts]} (mode-shortcuts mode context)]
    (for [s shortcuts :when s] (merge props s {:mode mode}))))

;; Modes of the focused pane plus pane-independent ones: {mode context}.
(flow/reg-sub ::mode->context
              (fn [{:keys [root active-pane-id]}]
                (merge (get-in root [:modes nil]) (get-in root [:modes active-pane-id])))
              {:root [::root] :active-pane-id [:app.pane.layout.state/active-pane-id]})
(flow/reg-sub ::root ::root)

(defn- invoker [handler]
  (if (vector? handler) (fn [& _] (apply flow/dispatch handler) true) handler))

(defn bind-shortcuts!
  "Binds the shortcuts of `mode->context` (modal ones only, if any are modal),
  in z-index then keystring order. Original: C8d."
  [mode->context]
  (let [active (for [[mode context] mode->context
                     s (shortcuts mode context)
                     :when (holds? (:when s) context)]
                 s)
        active (or (seq (filter :modal? active)) active)]
    (doseq [{:keys [type mode shortcut handler on-invoke-event] :or {type :keyboard}}
            (sort-by (juxt #(or (:z-index %) 0) :shortcut) active)
            :let [f (invoker (or handler on-invoke-event))
                  run (fn [e _] (f (get mode->context mode) e))]]
      (case type
        :keyboard (keyboard/bind-mode! mode shortcut run)
        :window-event (keyboard/bind-window-event! mode shortcut run)))))

(defn unbind-shortcuts! [modes] (doseq [m modes] (keyboard/unbind-mode! m)))
