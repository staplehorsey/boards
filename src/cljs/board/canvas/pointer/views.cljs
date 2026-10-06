(ns board.canvas.pointer.views
  "Runs the surface gesture machine (board.canvas.pointer.machine) for each
  mounted board canvas: feeds it window pointer and key events, carries out
  its effects, and lets object operations (moves, resizes) take over the
  pointer through register-operation!. Original: dre, qre, pre, fre, Ire-Kre,
  Lre, wse and the vVc registration (main.js:240160-240500, 460803-460830)."
  (:require [board.canvas.pointer.machine :as machine]
            [board.canvas.pointer.touch :as touch]
            [board.canvas.pointer.state]
            [board.hover.state]
            [board.selection.state :as selection]
            [board.viewport.auto-pan.views :as auto-pan]
            [board.viewport.state :as viewport]
            [red.keyboard :as keyboard]
            [red.react :as react]
            [uni.flow :as flow]))

(defonce ^{:doc "viewport-id -> the controller of the focused canvas. Original: Rre."} controllers (atom {}))
(defonce ^{:doc "Every live controller. Original: $qe."} all-controllers (atom #{}))

(defn stop-auto-pan
  "Original: IV."
  [db vk]
  (auto-pan/stop-if-running db vk))

(flow/reg-event ::stop-auto-pan stop-auto-pan)

(defn- page-pos
  "Original: Er."
  [^js e]
  (let [src (if (some? (.-pageX e)) e (some-> (.-touches e) (aget 0)))]
    (when src {:x (.-pageX src) :y (.-pageY src)})))

(def ^:private touch? touch/from-touch?)

(defn- navigation-target
  "The link under the pointer in the text of the object it is over, for a
  middle-button press or release: pressing and releasing on the same link
  opens it in a new tab instead of panning. Original: vre (with ure)."
  [vk ^js e]
  (when (= 1 (.-button e))
    ;; board.canvas.events requires this namespace through the selection views, so
    ;; its subscription is named without requiring it.
    (flow/sub @flow/app-db (keyword "board.canvas.events" "link-under-pointer") vk
              (flow/sub @flow/app-db ::viewport/window->board-pos vk (page-pos e)))))

(defn create-controller
  "Original: dre."
  [vk]
  (atom {:viewport-key vk :machine machine/initial-state :listeners {} :delegate nil :suppress-click nil}))

(def ^:private delegate-effects #{:delegate-move :delegate-finish :delegate-cancel :delegate-key})
(def ^:private local-effects #{:take-press :take-release :trace :suppress-click :auto-pan})
(def ^:private quiet-effects #{:pan-to :select-update})

(defn- run-delegate!
  "Calls the delegated operation for a delegate effect. Original: fre."
  [controller dom-event effect arg]
  (let [{:keys [delegate viewport-key]} @controller
        f (case effect
            :delegate-move (:move delegate)
            :delegate-key (:key delegate)
            :delegate-finish (:finish delegate)
            :delegate-cancel (:cancel delegate)
            nil)]
    (when (#{:delegate-finish :delegate-cancel} effect)
      (swap! controller assoc :delegate nil)
      (flow/dispatch ::stop-auto-pan viewport-key))
    (when f (f dom-event arg))))

(defn- apply-effects!
  "Original: pre."
  [controller ^js dom-event effects]
  (let [vk (:viewport-key @controller)
        board-effects (remove (fn [[e]] (or (local-effects e) (delegate-effects e))) effects)]
    (doseq [[effect arg] effects]
      (if (delegate-effects effect)
        (run-delegate! controller dom-event effect arg)
        (case effect
          (:take-press :take-release) (when dom-event (.stopPropagation dom-event) (.preventDefault dom-event))
          :auto-pan (case arg
                      :start (flow/dispatch ::auto-pan/start vk)
                      :stop (flow/dispatch ::stop-auto-pan vk))
          :suppress-click (swap! controller assoc :suppress-click arg)
          :dispose (case (:phase arg)
                     :drag-selecting (flow/dispatch ::stop-auto-pan vk)
                     :delegating (let [finish (get-in @controller [:delegate :finish])]
                                   (swap! controller assoc :delegate nil)
                                   (flow/dispatch ::stop-auto-pan vk)
                                   (when finish (finish nil {:reason :dispose})))
                     nil)
          nil)))
    (when (seq board-effects)
      (if (every? (fn [[e]] (quiet-effects e)) board-effects)
        (flow/dispatch :board.canvas.pointer.state/apply-effects vk (vec board-effects) :quiet)
        (flow/dispatch :board.canvas.pointer.state/apply-effects vk (vec board-effects))))))

(declare sync-listeners!)

(defn send!
  "Runs `event` through the machine. Returns the new machine state. Original: qre."
  ([controller event] (send! controller event nil))
  ([controller event dom-event]
   (let [state (:machine @controller)]
     (when (not= :disposed (:phase state))
       (let [{:keys [state effects]} (machine/transition state event)]
         (swap! controller assoc :machine state)
         (apply-effects! controller dom-event effects)
         (sync-listeners! controller)
         state)))))

;; ---------------------------------------------------------------------------
;; Window listeners, attached only while the machine needs them.

(defn- on-mouse-up
  "Original: xre."
  [controller ^js e]
  (let [target (navigation-target (:viewport-key @controller) e)
        pressed (get-in @controller [:machine :gesture :target])]
    (send! controller {:type :release :button (.-button e) :pos (page-pos e) :shift? (.-shiftKey e)
                       :target target}
           e)
    ;; The same link as at the press: it opens in a new tab.
    (when (and target (= target pressed))
      (js/window.open target "_blank" "noopener,noreferrer"))))

(defn- on-mouse-move
  "Original: wre."
  [controller ^js e]
  (when (instance? js/Element (.-target e))
    (let [state (send! controller {:type :move :pos (page-pos e) :buttons (when-not (touch? e) (.-buttons e))
                                   :shift? (.-shiftKey e)}
                       e)]
      (when (and state (not= :ready (:phase state))) (.preventDefault e)))))

(defn- on-touch-end
  "A touch ended: the last finger up releases a touch press, and ends a
  gesture several fingers made. Original: Are."
  [controller ^js e]
  (touch/->mouse! "mouseup" e)
  (when (zero? (.. e -touches -length))
    (when (and (< 1 (.. e -changedTouches -length)) (:touch? (:gesture (:machine @controller))))
      (send! controller {:type :cancel} e))
    (let [{:keys [touch? button]} (:blocking-press (:machine @controller))]
      (when touch? (send! controller {:type :release :button button} e)))))

(defn- on-touch-cancel
  "The browser cancelled the touch: cancels a touch gesture, then ends the
  touch. Original: Bre."
  [controller ^js e]
  (let [{:keys [gesture blocking-press]} (:machine @controller)]
    (when (or (:touch? gesture) (:touch? blocking-press))
      (when (:touch? gesture) (send! controller {:type :cancel} e))
      (on-touch-end controller e))))

(defn- on-blur [controller ^js e]
  (when (identical? js/window (.-target e)) (send! controller {:type :blur} e)))

(defn- on-cancel [controller e] (send! controller {:type :cancel} e))

(defn- on-key
  "Original: Cre."
  [controller down? ^js e]
  (let [k (keyboard/key-name e)]
    (cond
      (= "shift" k) (send! controller {:type :shift :shift? down?} e)
      (= "alt" k) (send! controller {:type :modifier :key :alt :down? down?} e)
      (and down? (= "esc" k)
           (or (not= :delegating (get-in @controller [:machine :phase]))
               (not (or (.-shiftKey e) (.-altKey e)))))
      (let [before (:machine @controller)
            after (send! controller {:type :escape} e)]
        (when (and after (not= before after)) (.stopPropagation e) (.preventDefault e))))))

(defn- on-click
  "Swallows the click that ends a gesture. Original: Dre."
  [controller ^js e]
  (let [{:keys [machine suppress-click]} @controller]
    (when (or (not= :ready (:phase machine)) (and suppress-click (= (:button suppress-click) (.-button e))))
      (.stopPropagation e)
      (.preventDefault e)
      (swap! controller assoc :suppress-click nil)
      (sync-listeners! controller))))

(defn- handlers
  "Original: Ire."
  [controller]
  {"mouseup" #(on-mouse-up controller %)
   "mousemove" #(on-mouse-move controller %)
   "keydown" #(on-key controller true %)
   "keyup" #(on-key controller false %)
   "click" #(on-click controller %)
   "auxclick" #(on-click controller %)
   "blur" #(on-blur controller %)
   "pointercancel" #(on-cancel controller %)
   "touchmove" #(touch/->mouse! "mousemove" %)
   "touchend" #(on-touch-end controller %)
   "touchcancel" #(on-touch-cancel controller %)})

(defn- needed-listeners
  "Original: Jre."
  [{:keys [machine suppress-click]}]
  (let [{:keys [phase gesture blocking-press space swallowed]} machine]
    (cond-> #{}
      (not= :ready phase) (into ["mousemove" "mouseup" "blur" "pointercancel" "keydown" "keyup" "click" "auxclick"])
      (and (= :delegating phase) (:touch? gesture)) (conj "touchmove")
      (or (:touch? gesture) (:touch? blocking-press)) (into ["touchend" "touchcancel"])
      (or blocking-press (seq swallowed)) (into ["mouseup" "blur"])
      (or (:down? space) (:armed? space)) (conj "blur")
      suppress-click (into ["click" "auxclick"]))))

(defn- sync-listeners!
  "Original: tre."
  [controller]
  (let [{:keys [listeners machine] :as c} @controller
        needed (if (= :disposed (:phase machine)) #{} (needed-listeners c))
        current (set (keys listeners))]
    (when (not= needed current)
      (let [hs (handlers controller)
            added (into {} (for [t needed :when (not (contains? current t))]
                             (let [h (get hs t)]
                               (.addEventListener js/window t h true)
                               [t h])))]
        (doseq [[t h] listeners :when (not (contains? needed t))]
          (.removeEventListener js/window t h true))
        (swap! controller assoc :listeners (merge (select-keys listeners needed) added))))))

;; ---------------------------------------------------------------------------
;; Presses

(defn- other-controller-busy?
  "Whether another canvas's machine owns the pointer. Original: are."
  [controller]
  (some (fn [c]
          (and (not= c controller)
               (let [{:keys [phase blocking-press]} (:machine @c)]
                 (or (some? blocking-press) (not (#{:ready :disposed} phase))))))
        @all-controllers))

(defn- on-window-mouse-down
  "Every press, before the canvas overlay sees it. Original: Kre."
  [controller ^js e]
  (when (:suppress-click @controller)
    (swap! controller assoc :suppress-click nil)
    (sync-listeners! controller))
  (let [target (.-target e)
        vk (:viewport-key @controller)
        surface (some-> (when (instance? js/Element target) (.closest target "[data-canvas-surface]"))
                        (.getAttribute "data-canvas-surface"))
        own? (= surface (str "canvas-surface-" (:viewport-id vk)))
        {:keys [phase gesture]} (:machine @controller)]
    (when (or own? (and (= :delegating phase) (:placement? gesture)))
      (send! controller {:type :press
                         :can-pan? (boolean (flow/sub @flow/app-db ::viewport/can-pan? vk))
                         :foreign-owner? (boolean (other-controller-busy? controller))
                         :touch? (touch? e)
                         :navigation-target (when own? (navigation-target vk e))
                         :navigation-target? (and own? (some? (navigation-target vk e)))
                         :button (.-button e)
                         :pos (page-pos e)
                         :native? (and own? (boolean (or (.-isContentEditable target)
                                                         (.closest target "input, textarea, select"))))
                         :take-placement-press? (or own? (some? surface))}
             e))))

(defn surface-press!
  "A press on the empty canvas. Original: Lre/Mre."
  [controller-ref ^js e & {:keys [pan-mode?]}]
  (when-let [controller @controller-ref]
    (let [vk (:viewport-key @controller)]
      (send! controller {:type :surface-press
                         :touch? (touch? e)
                         :button (.-button e)
                         :pos (page-pos e)
                         :shift? (.-shiftKey e)
                         :pan-mode? (boolean pan-mode?)
                         :can-pan? (boolean (flow/sub @flow/app-db ::viewport/can-pan? vk))
                         :selection-baseline (flow/sub @flow/app-db ::selection/selected-object-ids vk)}
             e))))

(defn register-operation!
  "Hands the pointer to an object operation of `family` (:move, :resize…)
  started by the press `e`. `op` has :move, :key, :finish and :cancel
  callbacks (fn [dom-event arg]). Returns the machine state when the
  operation took the pointer, else nil. Original: the vVc function."
  [vk family ^js e op]
  (when-let [controller (get @controllers (:viewport-id vk))]
    (when-not (other-controller-busy? controller)
      (let [before (:machine @controller)
            after (send! controller {:type :delegate-start :touch? (touch? e) :family family :button (.-button e)
                                     :pos (page-pos e) :placement? (boolean (:placement? op))}
                         e)]
        (when (and (= :ready (:phase before)) (= :delegating (:phase after)) (= family (get-in after [:gesture :family])))
          (swap! controller assoc :delegate (assoc op :family family))
          after)))))

(defn space-down!
  "The space key went down over viewport `vk`: arms panning. Original: the
  space branch of kVg."
  [vk ^js e]
  (when-let [controller (get @controllers (:viewport-id vk))]
    (send! controller {:type :space-down :repeat? (boolean (.-repeat e)) :modified? (boolean (or (.-altKey e) (.-metaKey e) (.-ctrlKey e) (.-shiftKey e)))
                       :foreign-owner? (boolean (other-controller-busy? controller))}
           e)))

(defn space-up!
  "Original: Wre."
  [vk]
  (when-let [controller (get @controllers (:viewport-id vk))]
    (send! controller {:type :space-up})))

(defn touch-pan!
  "A second finger went down: ends what the first started, as touch panning
  takes over. Original: Sre."
  [vk]
  (when-let [controller (get @controllers (:viewport-id vk))]
    (send! controller {:type :touch-pan})))

(defn cancel-operation!
  "Cancels the operation owning the pointer in viewport `vk`. Original: rge."
  [vk]
  (when-let [controller (get @controllers (:viewport-id vk))]
    (when (= :delegating (get-in @controller [:machine :phase]))
      (send! controller {:type :cancel}))))

(defn use-controller
  "Creates the viewport's controller for a mounted canvas overlay; while
  `active?` it owns window presses on the canvas. Original: wse."
  [vk active?]
  (let [ref (react/use-ref nil)]
    (react/use-effect
     (fn []
       (let [c (create-controller vk)]
         (set! (.-current ref) c)
         (swap! all-controllers conj c)
         (fn []
           (send! c {:type :dispose})
           (swap! all-controllers disj c)
           (when (identical? c (.-current ref)) (set! (.-current ref) nil)))))
     #js [(:viewport-id vk)])
    (react/use-effect
     (fn []
       (when-let [c (.-current ref)]
         (when active?
           (let [id (:viewport-id vk)
                 h #(on-window-mouse-down c %)]
             (swap! controllers assoc id c)
             (.addEventListener js/window "mousedown" h true)
             (fn []
               (.removeEventListener js/window "mousedown" h true)
               (swap! controllers (fn [m] (if (identical? (get m id) c) (dissoc m id) m)))
               (send! c {:type :blur}))))))
     #js [active? (:viewport-id vk)])
    ;; A ref-like object: deref gives the controller atom.
    (reify IDeref (-deref [_] (.-current ref)))))
