(ns board.canvas.pointer.machine
  "The canvas surface gesture machine: a pure function from a state and a
  pointer or key event to {:state :effects}. The runner
  (board.canvas.pointer.views) feeds it DOM events and carries out the effects.

  Phases: :ready, :pending (pressed, not yet dragged), :drag-selecting,
  :panning, :delegating (an object operation such as a move owns the pointer),
  :disposed.

  Events (by :type): :space-down :space-up :press :surface-press
  :delegate-start :move :release :shift :modifier :escape :blur :cancel
  :touch-pan :dispose.

  Effects: [:take-press] [:take-release] [:auto-pan :start|:stop]
  [:suppress-click {:button}] [:select-start {:origin :baseline}]
  [:select-update {:pos :shift?}] [:select-end] [:select-cancel {:baseline}]
  [:click-background {:shift?}] [:pan-start {:button :pos :transient?}]
  [:pan-to pos] [:pan-end {:button :transient? :armed?}] [:delegate-move]
  [:delegate-key {:key :down?}] [:delegate-finish {:reason :take?}]
  [:delegate-cancel {:reason}] [:arm] [:disarm] [:dispose {...}].

  Original: yje and its helpers (main.js:238718-238960).")

(def initial-state
  {:phase :ready :space {:down? false :armed? false} :gesture nil :blocking-press nil :swallowed #{}})

(defn button-mask
  "The MouseEvent.buttons bit of a MouseEvent.button. Original: Xge."
  [button]
  (case button 0 1 1 4 2 2 0))

(defn past-threshold?
  "Whether the pointer moved 4px or more on either axis. Original: Yge."
  [from to]
  (or (>= (js/Math.abs (- (:x to) (:x from))) 4)
      (>= (js/Math.abs (- (:y to) (:y from))) 4)))

(defn- stay [state] {:state state :effects []})
(defn- go [state effects] {:state state :effects (vec effects)})

(defn- cancelled-press
  "A press to wait out until its release. Original: $ge."
  [{:keys [button touch?]}]
  (cond-> {:button button :reason :cancelled} touch? (assoc :touch? true)))

(defn- start-pan
  "Original: uhe."
  [state {:keys [button pos can-pan? touch?]} transient?]
  (go (assoc state
             :phase :panning
             :gesture (cond-> {:button button :origin pos :transient? transient? :can-pan? (boolean can-pan?)}
                        touch? (assoc :touch? true))
             :blocking-press nil)
      [[:take-press] [:pan-start {:button button :pos pos :transient? transient?}]]))

(defn- pan-start-effects
  "Original: Bhe."
  [{:keys [button]} pos]
  [[:pan-start {:button button :pos pos :transient? (= 1 button)}]])

(defn- reset-gesture
  "Back to :ready, undoing the gesture in progress. Unless `await-release?` is
  false the press stays blocking until its release. Original: Che."
  [{:keys [phase gesture space] :as state} effects & {:keys [await-release?] :or {await-release? true}}]
  (if (= :ready phase)
    (go state effects)
    (go (assoc state :phase :ready :gesture nil :blocking-press (when await-release? (cancelled-press gesture)))
        (into (case phase
                :drag-selecting [[:select-cancel {:baseline (:selection-baseline gesture)}] [:auto-pan :stop]]
                :panning [[:pan-end {:button (:button gesture) :transient? (:transient? gesture)
                                     :armed? (boolean (:armed? space))}]]
                [])
              effects))))

(defn- end-delegation
  "Ends a delegated operation with `effect` (:delegate-finish or
  :delegate-cancel). Original: eie."
  [{:keys [gesture] :as state} effect reason await-release? extra & {:keys [take?]}]
  (go (assoc state :phase :ready :gesture nil :blocking-press (when await-release? (cancelled-press gesture)))
      (into [[effect (cond-> {:reason reason} (false? take?) (assoc :take? false))]] extra)))

(defn- swallow
  "Ignores a second button pressed during a gesture. Original: lie."
  [state button]
  (go (update state :swallowed conj button) [[:take-press]]))

(defn- press
  "A pointer press anywhere on the canvas surface (window capture phase).
  Original: wie."
  [state {:keys [take-placement-press? can-pan? foreign-owner? navigation-target touch? button
                 navigation-target? native? pos] :as event}]
  (let [state (update state :swallowed disj button)
        {:keys [phase space blocking-press gesture]} state
        same-button? (= button (:button gesture))]
    (cond
      (and (= :delegating phase) same-button? (:placement? gesture))
      (let [take? (not= false take-placement-press?)]
        (end-delegation state :delegate-finish :press take? (when take? [[:take-press]]) :take? take?))

      (and (= :delegating phase) same-button?)
      (end-delegation state :delegate-finish :missed-release true [[:take-press]])

      (and (not= :ready phase) same-button?) (reset-gesture state [[:take-press]])
      (not= :ready phase) (swallow state button)

      blocking-press
      (if (= button (:button blocking-press))
        (go (assoc state :blocking-press (assoc blocking-press :reason :cancelled)) [[:take-press]])
        (swallow state button))

      foreign-owner? (go (assoc state :blocking-press (cancelled-press event)) [[:take-press]])
      native? (stay state)

      (and (= 1 button) navigation-target? (not (:armed? space)))
      (go (assoc state
                 :phase :pending
                 :gesture {:button 1 :origin pos :pos pos :candidate :pan :target navigation-target
                           :can-pan? (boolean can-pan?)}
                 :blocking-press nil)
          [[:take-press]])

      (and (not= 2 button) (or (:armed? space) (= 1 button))) (start-pan state event true)

      (or (= 0 button) (= 2 button))
      (stay (assoc state :blocking-press (cond-> {:button button :reason :legacy} touch? (assoc :touch? true))))

      :else (stay state))))

(defn- move
  "Original: Fie."
  [{:keys [phase gesture] :as state} {:keys [pos buttons shift?]}]
  (let [held? (or (nil? buttons) (pos? (bit-and buttons (button-mask (:button gesture)))))
        moved (assoc gesture :pos pos :shift? (boolean shift?))
        lost (fn [] (reset-gesture state [] :await-release? false))]
    (case phase
      :pending
      (cond
        (not held?) (lost)
        (not (past-threshold? (:origin gesture) pos)) (stay (assoc state :gesture moved))
        (= :pan (:candidate gesture))
        (go (assoc state :phase :panning :gesture (assoc moved :origin pos :transient? (= 1 (:button gesture))))
            (pan-start-effects gesture pos))
        :else
        (go (assoc state :phase :drag-selecting :gesture moved)
            [[:select-start {:origin (:origin gesture) :baseline (:selection-baseline gesture)}]
             [:auto-pan :start]
             [:select-update {:pos pos :shift? (boolean shift?)}]]))

      :drag-selecting
      (if held?
        (go (assoc state :gesture moved) [[:select-update {:pos pos :shift? (boolean shift?)}]])
        (lost))

      :panning
      (cond
        (not held?) (lost)
        (:can-pan? gesture) (go (assoc state :gesture (assoc gesture :pos pos)) [[:pan-to pos]])
        :else (stay state))

      :delegating
      (if (or held? (:placement? gesture))
        (go (assoc state :gesture moved) [[:delegate-move]])
        (end-delegation state :delegate-finish :lost-release false []))

      (stay state))))

(defn- release
  "Original: Uie."
  [{:keys [phase gesture blocking-press space swallowed] :as state} {:keys [button pos shift? target]}]
  (let [suppress [[:take-release] [:suppress-click {:button button}]]]
    (cond
      (contains? swallowed button) (go (update state :swallowed disj button) suppress)

      (= :ready phase)
      (if (and blocking-press (= button (:button blocking-press)))
        (go (assoc state :blocking-press nil) (when (= :cancelled (:reason blocking-press)) suppress))
        (stay state))

      (and (= :delegating phase) (:placement? gesture) (= button (:button gesture))) (go state suppress)
      (not= button (:button gesture)) (stay state)
      (= :delegating phase) (end-delegation state :delegate-finish :release false [])

      :else
      (let [state (assoc state :phase :ready :gesture nil)
            shift? (boolean shift?)
            moved? (and pos (not= pos (:pos gesture)))]
        (case phase
          :pending
          (let [past? (and pos (past-threshold? (:origin gesture) pos))]
            (if (= :pan (:candidate gesture))
              (cond
                past? (go state (concat (pan-start-effects gesture (:origin gesture))
                                        (when (:can-pan? gesture) [[:pan-to pos]])
                                        [[:pan-end {:button button :transient? (= 1 button) :armed? (:armed? space)}]]
                                        suppress))
                (= target (:target gesture)) (stay state)
                :else (go state suppress))
              (if past?
                (go state [[:select-start {:origin (:origin gesture) :baseline (:selection-baseline gesture)}]
                           [:select-update {:pos pos :shift? shift?}]
                           [:select-end]
                           [:suppress-click {:button button}]])
                (go state [[:click-background {:shift? shift?}]]))))

          :drag-selecting
          (go state (concat (when moved? [[:select-update {:pos pos :shift? shift?}]])
                            [[:select-end] [:auto-pan :stop] [:suppress-click {:button button}]]))

          :panning
          (go state (concat (when (and moved? (:can-pan? gesture)) [[:pan-to pos]])
                            [[:pan-end {:button button :transient? (:transient? gesture) :armed? (:armed? space)}]
                             [:take-release]
                             [:suppress-click {:button button}]])))))))

(defn- surface-press
  "A press on the empty canvas (after objects had their chance)."
  [{:keys [phase blocking-press] :as state}
   {:keys [button pos shift? pan-mode? selection-baseline touch?] :as event}]
  (cond
    (not= :ready phase) (stay state)
    (and blocking-press (or (not= button (:button blocking-press)) (= :cancelled (:reason blocking-press)))) (stay state)
    (= 2 button) (stay state)
    (or pan-mode? (= 1 button)) (start-pan state event (= 1 button))
    (= 0 button)
    (stay (assoc state
                 :phase :pending
                 :gesture (cond-> {:button 0 :origin pos :pos pos :candidate :select :shift? (boolean shift?)
                                   :selection-baseline (set selection-baseline)}
                            touch? (assoc :touch? true))
                 :blocking-press nil))
    :else (stay state)))

(defn- delegate-start
  [{:keys [phase blocking-press] :as state} {:keys [button pos family placement? touch?]}]
  (if (and (= :ready phase)
           (or (nil? blocking-press)
               (and (= :legacy (:reason blocking-press)) (= button (:button blocking-press)))))
    (stay (assoc state
                 :phase :delegating
                 :gesture (cond-> {:button button :pos pos :family family :placement? (boolean placement?)}
                            touch? (assoc :touch? true))
                 :blocking-press nil))
    (stay state)))

(defn transition
  "Original: yje."
  [{:keys [phase space gesture blocking-press] :as state} {:keys [type] :as event}]
  (case type
    :space-down
    (let [{:keys [repeat? modified? foreign-owner?]} event]
      (if (or (:down? space) repeat?)
        (stay state)
        (let [armed? (and (not modified?) (= :ready phase) (nil? blocking-press) (not foreign-owner?))
              state (assoc state :space {:down? true :armed? armed?})]
          (if armed? (go state [[:arm]]) (stay state)))))

    :space-up
    (let [state (assoc state :space {:down? false :armed? false})]
      (if (and (:armed? space) (not= :panning phase)) (go state [[:disarm]]) (stay state)))

    :press (press state event)
    :surface-press (surface-press state event)
    :delegate-start (delegate-start state event)
    :move (move state event)
    :release (release state event)

    :shift
    (let [shift? (boolean (:shift? event))]
      (if (or (nil? gesture) (= shift? (:shift? gesture)))
        (stay state)
        (let [state (assoc-in state [:gesture :shift?] shift?)]
          (case phase
            :drag-selecting (go state [[:select-update {:pos (:pos gesture) :shift? shift?}]])
            :delegating (go state [[:delegate-key {:key :shift :down? shift?}]])
            (stay state)))))

    :modifier
    (if (= :delegating phase)
      (go state [[:delegate-key {:key (:key event) :down? (boolean (:down? event))}]])
      (stay state))

    :escape
    (let [armed? (:armed? space)
          state (cond-> state armed? (assoc-in [:space :armed?] false))]
      (case phase
        :ready (go state (when armed? [[:disarm]]))
        :delegating (end-delegation state :delegate-cancel :escape (not (:placement? gesture)) [])
        (reset-gesture state [])))

    :blur
    (let [disarm? (and (:armed? space) (not= :panning phase))
          state (assoc state :space {:down? false :armed? false})
          extra (when disarm? [[:disarm]])]
      (if (= :delegating phase)
        (end-delegation state :delegate-finish :blur (not (:placement? gesture)) extra)
        (reset-gesture state extra)))

    :cancel
    (if (= :delegating phase)
      (end-delegation state :delegate-cancel :pointer-cancel (not (:placement? gesture)) [])
      (reset-gesture state []))

    :touch-pan
    (cond
      (not (:touch? gesture)) (stay state)
      (and (= :delegating phase) (not (:placement? gesture)))
      (end-delegation state :delegate-finish :touch-pan true [])
      (and (#{:pending :drag-selecting} phase) (= :select (:candidate gesture)))
      (go (assoc state :phase :ready :gesture nil :blocking-press (cancelled-press gesture))
          (when (= :drag-selecting phase) [[:select-end] [:auto-pan :stop]]))
      :else (stay state))

    :dispose
    (go {:phase :disposed :space {:down? false :armed? false} :gesture nil :blocking-press nil :swallowed #{}}
        [[:dispose {:phase phase :gesture gesture :armed? (boolean (:armed? space))}]])

    (stay state)))
