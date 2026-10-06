(ns board.wireframe.divider.state
  "A wireframe line: placing it (the release adds it) and dragging either end
  of the selected one. Original: board.wireframe.divider.state (add-finish)
  and the divider's selection (divider-endpoint-handle, YUg with ZUg: the
  moved end follows the pointer, the rect is the box of the two ends and each
  end is kept relative to it)."
  (:require [board.canvas.pointer.handle :as handle]
            [board.canvas.pointer.views]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.views :as selection-views]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [uni.flow :as flow :refer [<sub]]))

;; The line is the placeholder drawn by dragging between its corners, which
;; add-move already sizes; adding it is as for any placed object.
(flow/reg-event ::add-finish (fn [db vk] (add-views/add-finish db vk)))

;; A line can be dragged out flat: it is as high as it is dragged, and ends on
;; the rect's top edge when it hasn't any height.
(defmethod add-views/min-size :w-divider [_] {:width 12 :height 0})

(defmethod add-views/on-add-move :w-divider [object]
  (assoc-in object [:data :to-rel :ry] (if (zero? (get-in object [:data :rect :height])) 0 1)))

;; ---------------------------------------------------------------------------
;; The ends

(defn ends
  "The two ends of line `object` on the board: [from to], each {:x :y}."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {frx :rx fry :ry} (get-in object [:data :from-rel] {:rx 0 :ry 0})
        {trx :rx try- :ry} (get-in object [:data :to-rel] {:rx 1 :ry 1})]
    [{:x (+ x (* frx width)) :y (+ y (* fry height))}
     {:x (+ x (* trx width)) :y (+ y (* try- height))}]))

(defn with-ends
  "`object` with its ends at `from` and `to`: its rect is their box and each is
  kept as a share of it."
  [object from to]
  (let [x0 (min (:x from) (:x to)) y0 (min (:y from) (:y to))
        w (js/Math.abs (- (:x from) (:x to))) h (js/Math.abs (- (:y from) (:y to)))
        rel (fn [{:keys [x y]}] {:rx (if (zero? w) 0 (/ (- x x0) w)) :ry (if (zero? h) 0 (/ (- y y0) h))})]
    (update object :data assoc
            :rect {:x x0 :y y0 :width w :height h}
            :from-rel (rel from) :to-rel (rel to))))

(defn- moved [db vk id end page-xy]
  (when-let [object (items/get-item db id)]
    (let [[from to] (ends object)
          pos (flow/sub db ::viewport/window->board-pos vk page-xy)
          line (if (= :from end) (with-ends object pos to) (with-ends object from pos))]
      (render/render-object line (placeholder/render-context db (:file-id vk))))))

(defn drag-update
  "The end follows the pointer; the line is only drawn moved until it is let go."
  [db vk id end page-xy]
  (if-let [line (moved db vk id end page-xy)]
    (transient/upsert db line)
    db))

(defn drag-finish
  "The line is saved with its end where it was let go."
  [db vk id end page-xy]
  (let [line (moved db vk id end page-xy)]
    (if line
      (-> (upd/update-object db line)
          (undo/reg-checkpoint :selected-object-ids #{id} :operation :undo/move-endpoint))
      db)))

(defn drag-cancel
  "Escape: the line is drawn as saved again."
  [db _vk id]
  (if-let [object (items/get-item db id)] (transient/upsert db object) db))

(defn start-drag!
  "A press on the handle of the `end` (:from or :to) of line `id`. Original: bVg and aVg."
  [vk id end ^js e]
  (when (zero? (.-button e))
    (.stopPropagation e)
    (.preventDefault e)
    (let [page (fn [^js e] {:x (.-pageX e) :y (.-pageY e)})
          last-xy (atom (page e))]
      (handle/start! vk e {:start [(fn [db] db)]
                           :move (fn [^js e] (reset! last-xy (page e)) [drag-update vk id end @last-xy])
                           :finish [(fn [db] (drag-finish db vk id end @last-xy))]
                           :cancel [drag-cancel vk id]}))))

(defn- end-handle [vk id end {:keys [x y]} zoom]
  [:g {:pointer-events :auto :data-wc "divider-endpoint-handle"
       :on-mouse-down #(start-drag! vk id end %) :style {:cursor "grab"}}
   [:circle {:cx x :cy y :r (* 12 zoom) :fill "rgba(0,0,0,0)"}]
   [:circle {:cx x :cy y :r (* 5 zoom) :stroke-width 1.5 :vector-effect :non-scaling-stroke :pointer-events :none
             :fill "white" :stroke "var(--us-selection-rect-875f4407)"}]])

(defmethod selection-views/object-selection* :w-divider [vk object]
  (let [zoom (<sub :board.viewport.state/zoom vk)
        [from to] (ends object)
        id (:item-id object)]
    [:<>
     ((get-method selection-views/object-selection* :default) vk object)
     [end-handle vk id :from from zoom]
     [end-handle vk id :to to zoom]]))
