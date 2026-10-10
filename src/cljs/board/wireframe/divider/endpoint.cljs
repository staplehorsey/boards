(ns board.wireframe.divider.endpoint
  "Dragging an end of a selected wireframe line. The other end stays; the
  line's rect becomes the box of the two points and its :from-rel and :to-rel
  say where they sit in it. Shift keeps the line at a multiple of 45 degrees
  from the other end; the guides and the grid snap the end unless snapping is
  off. Original: board.selection.views (aVg, bVg) with
  board.wireframe.divider.state (YUg, ZUg, WUg, UUg, FLh) and w4c."
  (:require [board.canvas.pointer.handle :as handle]
            [board.grid.state :as grid]
            [board.guides.model :as guides]
            [board.guides.state]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.toggle]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [board.wireframe.divider.state]
            [items.state :as items]
            [uni.flow :as flow]))

(defn end-point
  "Where end `end` (:from or :to) of divider `object` is. Original: rq of its
  rel in its rect."
  [object end]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {:keys [rx ry]} (get-in object [:data (if (= end :from) :from-rel :to-rel)]
                                (if (= end :from) {:rx 0 :ry 0} {:rx 1 :ry 1}))]
    {:x (+ x (* rx width)) :y (+ y (* ry height))}))

(defn- rel-in
  "`point` as a fraction of `rect`'s size (0 along a side without size).
  Original: AYa."
  [{:keys [x y]} rect]
  {:rx (if (zero? (:width rect)) 0 (/ (- x (:x rect)) (:width rect)))
   :ry (if (zero? (:height rect)) 0 (/ (- y (:y rect)) (:height rect)))})

(defn- box
  "The rect between two points, its size never negative. Original: kZa."
  [a b]
  {:x (min (:x a) (:x b)) :y (min (:y a) (:y b))
   :width (js/Math.abs (- (:x b) (:x a))) :height (js/Math.abs (- (:y b) (:y a)))})

(defn constrain
  "`point` (an end being moved) kept at a multiple of 45 degrees from `fixed`,
  the diagonals as long as its two legs are on average. Original: w4c, from
  `d` on."
  [point fixed]
  (let [deg (/ (* 180 (js/Math.atan2 (- (:y point) (:y fixed)) (- (:x point) (:x fixed)))) js/Math.PI)
        d (* 45 (js/Math.round (/ deg 45)))]
    (case d
      (-90 90) {:x (:x fixed) :y (:y point)}
      (0 -180 180) {:x (:x point) :y (:y fixed)}
      (let [a (/ (+ (js/Math.abs (- (:x fixed) (:x point))) (js/Math.abs (- (:y fixed) (:y point)))) 2)]
        {:x (if (#{-45 45} d) (+ (:x fixed) a) (- (:x fixed) a))
         :y (if (#{-135 -45} d) (- (:y fixed) a) (+ (:y fixed) a))}))))

(defn- placed
  "End `pos`, snapped to the snap points and the grid, then kept at an angle
  from `fixed` with shift. Original: w4c."
  [db vk pos fixed snap? shift?]
  (let [p (if snap?
            (select-keys (guides/snap-pos pos (flow/sub db :board.guides.state/snap-distance vk)
                                          (alignment/active-snap-points db vk)
                                          (flow/sub db ::grid/grid-size vk))
                         [:x :y])
            pos)]
    (if shift? (constrain p fixed) p)))

(defn moved-divider
  "`object` with end `end` at `pos`. Original: YUg."
  [db vk object end pos snap? shift?]
  (let [fixed (end-point object (if (= end :from) :to :from))
        p (placed db vk pos fixed snap? shift?)
        [from to] (if (= end :from) [p fixed] [fixed p])
        rect (box from to)]
    [(update object :data assoc :rect rect :from-rel (rel-in from rect) :to-rel (rel-in to rect)) p]))

(defmethod add-views/dragged-placeholder :w-divider [db vk object start-page-pos {:keys [page-xy shift?]}]
  ;; Drawing a line out with the line tool: from where the press was to the
  ;; pointer, whichever way it goes. Original: MUg (the press) and NUg (the drag).
  (let [snap? (not (flow/sub db :board.guides.state.toggle/no-snap?))
        start (placed db vk (flow/sub db ::viewport/window->board-pos vk start-page-pos) nil snap? false)
        end (placed db vk (flow/sub db ::viewport/window->board-pos vk page-xy) start snap? shift?)
        rect (box start end)]
    (update object :data assoc :rect rect :from-rel (rel-in start rect) :to-rel (rel-in end rect))))

(flow/reg-sub ::moving ::moving)

(flow/reg-event :board.wireframe.divider.state/select-endpoint
                ;; Original: UUg.
                (fn [db id end] (assoc db ::moving {:id id :end end})))

(defn drag-update
  "Moves the end under the pointer. Original: ZUg."
  [db vk page-xy snap? shift?]
  (if-let [{:keys [id end]} (::moving db)]
    (if-let [object (items/get-item db id)]
      (let [pos (flow/sub db ::viewport/window->board-pos vk page-xy)
            [moved p] (moved-divider db vk object end pos snap? shift?)]
        (-> (upd/update-object db (render/render-object moved (placeholder/render-context db (:parent-id object))))
            (assoc-in [::moving :point] p)))
      db)
    db))

(defn drag-finish
  "Original: FLh with the checkpoint of the handle's operation."
  [db id]
  (cond-> (dissoc db ::moving)
    (items/get-item db id) (undo/reg-checkpoint :selected-object-ids #{id} :operation :undo/move-anchor)))

(defn drag-cancel [db _id] (dissoc db ::moving))

(defn start-drag!
  "A press on the handle of end `end` of divider `object`. The pointer runner
  owns the drag, so Escape cancels it. Original: aVg."
  [vk object end ^js e]
  (when (zero? (.-button e))
    (let [id (:item-id object)
          page (fn [^js e] {:x (.-pageX e) :y (.-pageY e)})]
      (.stopPropagation e)
      (when (handle/start! vk e {:start [identity]
                           :no-start-checkpoint? true
                           :move (fn [^js ev]
                                   [drag-update vk (page ev)
                                    (not (flow/sub @flow/app-db :board.guides.state.toggle/no-snap?))
                                    (.-shiftKey ev)])
                           :finish [drag-finish id]
                           :cancel [drag-cancel id]})
        (flow/dispatch-sync :board.wireframe.divider.state/select-endpoint id end))
      (.preventDefault e))))
