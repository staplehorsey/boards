(ns board.sequence-diagram.compound.quickadd
  "The quick-add of a selected sequence diagram: the \"+\" slots between and
  beside its participants that add a participant, and, along each lifeline,
  the pill (or the two halves of one) that adds an event to the participant
  next to it, or to a new one at the end. Shown while the pointer is over the
  board, the diagram is not being edited or dragged and the plan's object
  limit is not reached.
  Original: LGh with aGh/cGh/gGh (the slots) and KGh/JGh/hGh/iGh/FGh/IGh/tGh/EGh
  (the pills; main.js:332869-333203). The previews of what a click adds are the
  faint rect and line here (the original draws the part itself, GHi/yBd).
  The sequence diagram actor's own quick-add pill is board.sequence-diagram.quickadd."
  (:require [board.input.state :as input]
            [items.state]
            [board.movable.views.selection :as sel]
            [board.object.state.bounds]
            [board.pointer.state.busy]
            [board.sequence-diagram.compound :as compound]
            [board.sequence-diagram.compound.state :as state]
            [board.sequence-diagram.compound.drag :as drag]
            [board.sequence-diagram.diagram :as diagram]
            [board.sequence-diagram.quickadd :as actor-quickadd]
            [board.state.access]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(def ^:private participant-width "A new participant's width. Original: N_f's rect." 192)

;; ---------------------------------------------------------------------------
;; The slots

(defn slots
  "Where a participant can be added to `object`: {:index :x :y :end? :side}, in
  the board's coordinates; the two ends (40 out from the first and last
  participants) and the middle of each gap, at the height of the participants'
  tops plus 25. Original: aGh."
  [object]
  (let [origin (compound/object-rect object)
        ps (diagram/participants object)
        rects (mapv #(let [r (get-in (diagram/positions object) [(:identifier %) :rect])]
                       (assoc r :x (+ (:x r) (:x origin)) :y (+ (:y r) (:y origin))))
                    ps)
        n (count rects)]
    (when (pos? n)
      (let [y (+ (:y (first rects)) 25)]
        (-> [{:index 0 :x (- (:x (first rects)) 40) :y y :end? true :side :left}]
            (into (for [i (range (dec n))]
                    {:index (inc i) :x (/ (+ (rect/right (nth rects i)) (:x (nth rects (inc i)))) 2) :y y :end? false}))
            (conj {:index n :x (+ (rect/right (peek rects)) 40) :y y :end? true :side :right}))))))

(defn- end-room
  "The rect a participant added at an end of `object` would take: 64 beside the
  first or last one, over the diagram's height. Original: bGh and cGh."
  [object {:keys [side]}]
  (let [r (compound/object-rect object)
        ps (diagram/participants object)
        edge (get-in (diagram/positions object) [(:identifier (if (= :left side) (first ps) (peek ps))) :rect])
        edge-x (+ (:x r) (:x edge))]
    {:x (if (= :left side) (- edge-x 64 participant-width) (+ edge-x (:width edge) 64))
     :y (:y r) :width participant-width :height (:height r)}))

(defn- slot-free?
  "Whether nothing else is where a participant added at the end slot would
  go. The gaps are always free. Original: cGh."
  [db vk object slot]
  (or (not (:end? slot))
      (empty? (remove #{(:item-id object)}
                      (map :item-id (flow/sub db :board.object.state.bounds/objects-touching-rect (:file-id vk) (end-room object slot)))))))

(defn- slot-view [vk object {:keys [index x y] :as slot}]
  (r/with-let [hover? (r/atom false)]
    (let [zoom (<sub ::viewport/zoom vk)
          q (* zoom 30)]
      [:g {:on-mouse-leave #(reset! hover? false)}
       [:rect {:x (- x q) :y (- y q) :width (* 2 q) :height (* 2 q) :fill "rgba(0,0,0,0)"
               :on-mouse-enter #(reset! hover? true)}]
       [sel/overlay-button {:viewport-key vk :center {:x x :y y} :icon :quickadd-plus-20
                            :data-wc (str "sd-add-participant-" index)
                            :on-mouse-down (fn [^js e]
                                             (.preventDefault e)
                                             (.stopPropagation e)
                                             (flow/dispatch ::add-participant vk (:item-id object) index))}]
       (when (and @hover? (:end? slot))
         ;; What a click adds, faint.
         (let [{:keys [x y width height]} (end-room object slot)]
           [:rect {:x x :y y :width width :height (min height 80) :rx 8 :ry 8 :fill "rgba(0,0,0,0.05)"
                   :stroke "oklch(58% 0.230702 301)" :stroke-opacity 0.4 :stroke-width zoom :pointer-events :none}]))])))

(flow/reg-event ::add-participant
                (fn [db vk id index]
                  (state/add-participant db vk id index)))

;; ---------------------------------------------------------------------------
;; The pills along the lifelines

(defn event-index
  "Where an event added at height `y` (relative to the diagram) goes: after the
  events whose middle is above it. Original: iGh."
  [object y]
  (let [positions (diagram/positions object)
        mids (map #(let [{ry :y rh :height} (get-in positions [(:identifier %) :rect])] (+ ry (/ rh 2)))
                  (diagram/events object))]
    (or (first (keep-indexed (fn [i m] (when (< y m) i)) mids)) (count mids))))

(defn- on-event?
  "Whether height `y` (relative to the diagram) is on an event of participant
  `id`: at one that starts or ends there, or one that passes it. Original: hGh."
  [object id y]
  (let [positions (diagram/positions object)
        ps (diagram/participants object)
        order (into {} (map-indexed (fn [i p] [(:identifier p) i])) ps)]
    (boolean
     (some (fn [{:keys [from to] :as e}]
             (let [pos (get positions (:identifier e))
                   t (+ (:y (get-in positions [from :rect])) (or (:dy pos) 0))
                   touches? (or (= from id) (= to id))
                   between? (and (not= from to) (get order id) (get order from) (get order to)
                                 (< (min (order from) (order to)) (order id) (max (order from) (order to))))]
               (cond (and touches? (= from to)) (<= (- t 12) y (+ t (:height (:rect pos) 0) 12))
                     touches? (< (js/Math.abs (- y t)) 12)
                     between? (<= (- t 12) y (+ t 12)))))
           (diagram/events object)))))

(defn- neighbor
  "The participant `dir` (:left or :right) of participant index `i`."
  [ps i dir]
  (nth ps (case dir :left (dec i) :right (inc i)) nil))

(defn add-event-to-neighbor
  "An event from participant `id` to its neighbor, at height `y`. Original: FGh."
  [db vk object-id id other y]
  (let [object (flow/sub db :items.state/item object-id)]
    (state/add-event db vk object-id id other (event-index object y))))

(defn add-event-to-new-participant
  "A participant at `index` and an event to it from participant `id`, at
  height `y`, as one change. Original: IGh."
  [db vk object-id id index y]
  (let [before (flow/sub db :items.state/item object-id)
        i (event-index before y)
        new-id (random-uuid)
        db (state/add-participant db vk object-id index :edit? false)
        object (flow/sub db :items.state/item object-id)
        added (some #(when-not (some #{(:identifier %)} (map :identifier (diagram/participants before))) (:identifier %))
                    (diagram/participants object))]
    (state/add-event db vk object-id id (or added new-id) i)))

(flow/reg-event ::add-event-to-neighbor add-event-to-neighbor)
(flow/reg-event ::add-event-to-new-participant add-event-to-new-participant)

(defn- pill-region
  "Where the pill follows the pointer for participant `id`: 164 wide over its
  lifeline, from below its box to the end of the lifeline. Original: JGh."
  [object id]
  (let [origin (compound/object-rect object)
        {:keys [rect stem-height]} (get (diagram/positions object) id)
        cx (+ (:x origin) (:x rect) (/ (:width rect) 2))
        top (+ (:y origin) (:y rect) (:height rect) 8)
        bottom (+ (:y origin) (:y rect) stem-height)]
    {:x (- cx 82) :y top :width 164 :height (- bottom top) :cx cx}))

(defn- participant-pills [vk object ps i pointer]
  (r/with-let [hover (r/atom nil)]
    (let [db @flow/app-db
          id (:identifier (nth ps i))
          origin (compound/object-rect object)
          region (pill-region object id)
          zoom (<sub ::viewport/zoom vk)
          rel-y (when pointer (- (:y pointer) (:y origin)))]
      (when (and pointer (pos? (:height region)) (rect/contains-point? region pointer) (not (on-event? object id rel-y)))
        (let [y (max (:y region) (min (rect/bottom region) (:y pointer)))
              rel (- y (:y origin))
              side-option (fn [dir]
                            (if-let [n (neighbor ps i dir)]
                              {:kind :neighbor :other (:identifier n) :x (let [r (get-in (diagram/positions object) [(:identifier n) :rect])]
                                                                           (+ (:x origin) (:x r) (/ (:width r) 2)))}
                              (let [slot {:end? true :side dir}]
                                (when (slot-free? db vk object slot)
                                  {:kind :new :index (case dir :left i :right (inc i))}))))
              left (side-option :left)
              right (side-option :right)
              expanded? (some? @hover)
              press! (fn [opt ^js e]
                       (.preventDefault e)
                       (.stopPropagation e)
                       (case (:kind opt)
                         :neighbor (flow/dispatch ::add-event-to-neighbor vk (:item-id object) id (:other opt) rel)
                         :new (flow/dispatch ::add-event-to-new-participant vk (:item-id object) id (:index opt) rel)))]
          (when (or left right)
            [:g
             (when-let [opt (case @hover :left left :right right nil)]
               (when (= :neighbor (:kind opt))
                 [:line {:x1 (:cx region) :y1 y :x2 (:x opt) :y2 y :stroke "oklch(58% 0.230702 301)" :stroke-opacity 0.4
                         :stroke-width (* 2 zoom) :pointer-events :none}]))
             [:g {:transform (str "translate(" (:cx region) "," y ") scale(" zoom ")")
                  :on-mouse-leave #(reset! hover nil)}
              [:g {:data-wc "sd-event-pill" :on-mouse-enter #(when-not @hover (reset! hover (if left :left :right)))}
               (when left
                 [:g {:on-mouse-enter #(reset! hover :left)}
                  [actor-quickadd/half :left (= :left @hover) #(press! left %) expanded?]])
               (when right
                 [:g {:on-mouse-enter #(reset! hover :right)}
                  [actor-quickadd/half :right (= :right @hover) #(press! right %) expanded?]])]]]))))))

;; ---------------------------------------------------------------------------

(defn hover-layer
  "The slots and pills of the selected diagram `object`. Original: LGh."
  [vk object]
  (let [id (:item-id object)
        pointer (<sub ::viewport/pointer-pos vk)
        db @flow/app-db
        busy? (<sub :board.pointer.state.busy/pointer-busy?)
        writable? (<sub :board.state.access/readwrite? vk)
        editing? (<sub ::input/is-input-object-id? id vk)
        limit? (<sub :workspace.state.get/object-limit-reached?)
        dragging? (some? (<sub ::drag/drag-state id))
        over? (<sub ::viewport/pointer-over-canvas? vk)]
    (when (and writable? pointer over? (not busy?) (not editing?) (not limit?) (not dragging?))
      (let [ps (diagram/participants object)]
        [:g
         (for [slot (slots object) :when (slot-free? db vk object slot)]
           ^{:key (:index slot)} [slot-view vk object slot])
         (for [i (range (count ps))]
           ^{:key (str "pill-" (:identifier (nth ps i)))} [participant-pills vk object ps i pointer])]))))
