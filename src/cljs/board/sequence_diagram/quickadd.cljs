(ns board.sequence-diagram.quickadd
  "The quick-add pill at the lifeline of a selected sequence diagram actor:
  with the pointer on the lifeline, a pill at its height offers a connector
  to the nearest actor on either side at that height; a click adds it (opened
  for its text) and a drag draws one to wherever it is let go. Original:
  board.sequence-diagram.state (N7e, P7e, T7e, U7e, V7e, X7e, R7e, Q7e,
  L7e; main.js:285877-286023, 479359-479452) and the pill views iHh, eHh,
  mHh, nHh (main.js:333437-333560)."
  (:require [board.connector.state.add :as connector-add]
            [clojure.walk :as walk]
            [board.grid.state]
            [board.input.state :as input]
            [board.movable.views.selection :as sel]
            [board.object.state.add :as object-add]
            [board.object.state.bounds]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [board.movable.state.add]
            [board.object.render]
            [board.placeholder.state]
            [board.guides.state.toggle]
            [board.object.model.default-style :as style-model]
            [board.object.state.upd :as upd]
            [board.pointer.state.busy]
            [board.sequence-diagram.model :as model]
            [board.viewport.state]
            [geom.rect :as rect]
            [items.state :as items]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(defn target
  "Where a connector quick-added at `actor` toward `dir` at height `y`
  goes: {:actor the nearest one that way, :y the height (on the grid unless
  snapping is off)}; nil when there is none. Original: T7e."
  [db vk actor dir y]
  (let [children (get-in db [:items (:file-id vk) :woc :items])
        y (if (flow/sub db :board.guides.state.toggle/no-snap?)
            y
            (let [g (flow/sub db :board.grid.state/grid-size vk)] (if (pos? g) (* g (js/Math.round (/ y g))) y)))]
    (when-let [to (model/nearest-actor children actor dir y)]
      {:actor to :y y})))

(defn- extend-stems
  "A connector at `y` between actors `a` and `b` less than 90px above the end
  of a lifeline lengthens the lifelines of all the actors joined with them to
  reach 90px below the lowest. Original: R7e (with Q7e)."
  [db vk a b y]
  (let [children (get-in db [:items (:file-id vk) :woc :items])
        bottom (fn [o] (+ (:y (model/rect-of o)) (model/stem-height o)))
        short? (fn [o] (< (model/stem-height o) (+ (- y (:y (model/rect-of o))) 90)))]
    (if (or (short? a) (short? b))
      (let [k (+ (max (bottom a) (bottom b)) 90)
            group (into {} (map (juxt :item-id identity)) (concat (model/connected children (:item-id a)) (model/connected children (:item-id b)) [a b]))]
        (reduce (fn [db o]
                  (let [need (- k (:y (model/rect-of o)))]
                    (if (< (model/stem-height o) need)
                      (upd/update-object db (model/with-stem-height o need))
                      db)))
                db (vals group)))
      db)))

(defn- lifeline-pos [actor y] {:x (model/center-x actor) :y y})

(defn add-connector
  "Adds a connector from actor `actor-id` to the nearest actor to its `dir`
  at height `y`, in the style of the one nearest at the actor, selected and
  opened for its text. Original: U7e."
  [db vk actor-id dir y]
  (let [actor (items/get-item db actor-id)
        children (get-in db [:items (:file-id vk) :woc :items])]
    (if-let [{to :actor y :y} (target db vk actor dir y)]
      (let [like (model/nearest-connector children actor y)
            from-pos (lifeline-pos actor y)
            to-pos (lifeline-pos to y)
            nc {:id (random-uuid) :from (connector-add/end from-pos actor) :to (connector-add/end to-pos to)
                :last-pos to-pos :viewport-key vk :connector-type :elbow}]
        (-> (extend-stems db vk actor to y)
            (assoc ::connector-add/new-connector nc)
            (cond-> like (assoc ::connector-add/like-this (dissoc (style-model/default-style-data like) :rect)))
            (connector-add/add-connector-finish vk)))
      db)))

(flow/reg-event ::add-connector add-connector)

;; ---------------------------------------------------------------------------
;; Drawing a connector from the pill

(defonce ^:private drag-listeners (atom nil))

(defn- remove-listeners! []
  (doseq [[t h] @drag-listeners] (.removeEventListener js/window t h))
  (reset! drag-listeners nil))

(defn start-drag
  "The connector from actor `actor-id` at height `y` is drawn, to where the
  pointer is let go. Original: V7e (BEd) and X7e (W7e)."
  [db vk actor-id y]
  (let [actor (items/get-item db actor-id)]
    (connector-add/add-connector-start db vk {:start-pos (lifeline-pos actor y) :from-object actor :connector-type :elbow})))

(defn end-drag
  "Lets go: the connector is added, and the lifelines it lands near the end
  of are lengthened (X7e). Original: X7e."
  [db vk actor-id]
  (let [nc (::connector-add/new-connector db)
        actor (items/get-item db actor-id)
        to (some-> nc :to :object)
        y (get-in nc [:from :pos :y])
        db (if (and to (model/actor? to)) (extend-stems db vk actor to y) db)]
    (connector-add/add-connector-finish db vk)))

(flow/reg-event ::start-drag start-drag)
(flow/reg-event ::end-drag end-drag)

(defn- press!
  "A press on the pill at height `y` of actor `actor-id`, toward `dir`:
  released near where it began it adds a connector there (a click), moved
  far (10px) it draws one to where it is let go."
  [vk ^js e actor-id dir y]
  (when (zero? (.-button e))
    (.stopPropagation e)
    (.preventDefault e)
    (let [start {:x (.-pageX e) :y (.-pageY e)}
          drawing? (atom false)]
      (remove-listeners!)
      (reset! drag-listeners
              {"mousemove" (fn [^js ev]
                             (let [p {:x (.-pageX ev) :y (.-pageY ev)}]
                               (when (and (not @drawing?)
                                          (>= (js/Math.hypot (- (:x p) (:x start)) (- (:y p) (:y start))) 10))
                                 (reset! drawing? true)
                                 (flow/dispatch-sync ::start-drag vk actor-id y))
                               (when @drawing?
                                 (flow/dispatch-sync :board.connector.state.add/add-connector-move vk p :quiet))))
               "mouseup" (fn [^js ev]
                           (when (zero? (.-button ev))
                             (remove-listeners!)
                             (if @drawing?
                               (flow/dispatch-sync ::end-drag vk actor-id)
                               (flow/dispatch-sync ::add-connector vk actor-id dir y))))})
      (doseq [[t h] @drag-listeners] (.addEventListener js/window t h)))))

;; ---------------------------------------------------------------------------
;; The pill

(defn- strip-hover-props
  "The drawing without its :hover-props, which only the canvas painter reads
  (a DOM element given them warns)."
  [gfx]
  (walk/postwalk #(if (map? %) (dissoc % :hover-props) %) gfx))

(def ^:private pill-fill "oklch(33% 0.029558 248)")
(def ^:private pill-hover-fill "oklch(58% 0.230702 301)")

(defn- half
  "One half of the pill, to its `side`; it lights when the pointer is on it."
  [side hover? on-mouse-down expanded?]
  (let [path (if (= :left side)
               "M0 -12H-12C-18.63 -12 -24 -6.63 -24 0C-24 6.63 -18.63 12 -12 12H0Z"
               "M0 -12H12C18.63 -12 24 -6.63 24 0C24 6.63 18.63 12 12 12H0Z")
        sign (if (= :left side) -1 1)]
    [:g {:style {:cursor "pointer"}}
     [:path {:d path :fill (if hover? pill-hover-fill pill-fill)}]
     (when expanded?
       [:path {:d (str "M" (* sign 17) " 0H" (* sign 7) " M" (* sign 10) " -3L" (* sign 7) " 0L" (* sign 10) " 3")
               :fill "none" :stroke "white" :stroke-width 1.5
               :stroke-linecap :round :stroke-linejoin :round :pointer-events :none}])
     [:rect {:x (if (= :left side) -24 0) :y -12 :width 24 :height 24 :fill "rgba(0,0,0,0)" :pointer-events :auto
             :on-mouse-down on-mouse-down}]]))

(defn pill
  "The quick-add pill for the selected sd-actor `object`, when the pointer is
  on its lifeline. Original: mHh with iHh and eHh."
  [vk object]
  (r/with-let [hover (r/atom nil)]
    (let [pointer (<sub :board.viewport.state/pointer-pos vk)
          zoom (<sub :board.viewport.state/zoom vk)
          busy? (<sub :board.pointer.state.busy/pointer-busy?)
          stem (model/stem-rect object 80)
          region {:x (:x stem) :y (+ (:y stem) 12) :width (:width stem) :height (- (:height stem) 12 8)}]
      (when (and pointer (not busy?) (pos? (:height region)) (rect/contains-point? region pointer))
        (let [id (:item-id object)
              y (max (+ (:y region) (* 15 zoom)) (min (- (rect/bottom region) (* 15 zoom)) (:y pointer)))
              db @flow/app-db
              left (target db vk object :left y)
              right (target db vk object :right y)
              x (model/center-x object)
              expanded? (some? @hover)]
          (when (or left right)
            [:g
             ;; The connector a click adds, faint.
             (when-let [side @hover]
               (when-let [{:keys [actor y]} (case side :left left :right right)]
                 [:g {:opacity 0.4 :pointer-events :none}
                  [:line {:x1 x :y1 y :x2 (model/center-x actor) :y2 y :stroke pill-hover-fill :stroke-width (* 2 zoom)}]]))
             [:g {:transform (str "translate(" x "," y ") scale(" zoom ")")
                  :on-mouse-leave #(reset! hover nil)}
              [:g {:data-wc "sd-quickadd-pill" :on-mouse-enter #(when-not @hover (reset! hover :left))}
               (when left
                 [:g {:on-mouse-enter #(reset! hover :left)}
                  [half :left (= :left @hover) #(press! vk % id :left y) expanded?]])
               (when right
                 [:g {:on-mouse-enter #(reset! hover :right)}
                  [half :right (= :right @hover) #(press! vk % id :right y) expanded?]])]]]))))))

;; ---------------------------------------------------------------------------
;; Adding an actor beside one

(defn side-free?
  "Whether nothing is in the way of an actor added to the `dir` of `actor`:
  the 24px beside it and the room the new actor would take. Original: WGh."
  [db vk actor dir]
  (let [r (model/rect-of actor)
        probe (if (= :left dir)
                (assoc r :x (- (:x r) 24) :width 24)
                (assoc r :x (+ (:x r) (:width r)) :width 24))]
    (empty? (remove #{(:item-id actor)}
                    (flow/sub db :board.object.state.bounds/objects-touching-rect (:file-id vk) probe)))))

(defn new-actor
  "An actor like `actor` (its style and size, not its icon or text) at `rect`.
  Original: J7e."
  [db actor rect]
  (let [fresh (board.movable.state.add/new-object db {:type :sd-actor} (:parent-id actor))]
    (-> fresh
        (update :data merge (-> (:data actor)
                                (dissoc :icon-name :icon-deco :content :hitboxes :gfx)
                                (select-keys [:style :stem-height])))
        (assoc-in [:data :rect] rect))))

(defn add-actor-beside
  "Adds an actor to the `dir` of actor `actor-id`, selected and opened for its
  text. Original: K7e."
  [db vk actor-id dir]
  (let [actor (items/get-item db actor-id)
        fresh (new-actor db actor (model/beside-rect actor dir))
        db (-> (object-add/add-object db fresh) (selection/select-object vk fresh))]
    (-> (undo/reg-checkpoint db :operation :undo/add)
        (input/set-input-object-id (:item-id fresh) vk :force? true :first-edit? true :autoselect :all))))

(flow/reg-event ::add-actor-beside add-actor-beside)

(defn- side-button [_object _vk _dir]
  (let [hover? (r/atom false)]
    (fn [object vk dir]
      (let [zoom (<sub :board.viewport.state/zoom vk)
            r (model/rect-of object)
            center {:x (if (= :left dir) (- (:x r) (* 24 zoom)) (+ (:x r) (:width r) (* 24 zoom)))
                    :y (+ (:y r) (/ (:height r) 2))}]
        [:g
         (when @hover?
           (let [copy (new-actor @flow/app-db object (model/beside-rect object dir))
                 copy (board.object.render/render-object copy (board.placeholder.state/render-context @flow/app-db (:parent-id object)))]
             ^{:key "ghost"} [:g {:opacity 0.5 :pointer-events :none} (strip-hover-props (get-in copy [:data :gfx]))]))
         [sel/overlay-button {:viewport-key vk :center center :icon :quickadd-plus-20 :pos dir :mini-pos dir
                              :button-hover?- hover? :data-wc (str "sd-actor-add-" (name dir))
                              :on-mouse-down (fn [^js e]
                                               (.preventDefault e)
                                               (.stopPropagation e)
                                               (flow/dispatch ::add-actor-beside vk (:item-id object) dir))}]]))))

(defn side-buttons
  "The add-beside buttons on the free sides of a selected actor. Original: bHh."
  [object vk]
  (let [db @flow/app-db]
    [:g
     (doall
      (for [dir [:left :right]
            :when (side-free? db vk object dir)]
        ^{:key dir} [side-button object vk dir]))]))
