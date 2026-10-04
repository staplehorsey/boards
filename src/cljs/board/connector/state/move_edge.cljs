(ns board.connector.state.move-edge
  "Dragging the middle run of a selected elbow connector, which pins it
  there. Original: board.connector.state.move-edge (QGg, RGg, UGg) and
  board.connector.views.elbow (hoh, Mki, Qki).
  TODO(port): runs other than the middle of a three-run route, auto-pins,
  guides snapping (MGg) beyond the grid, no-snap, the transient render."
  (:require [board.canvas.pointer.handle]
            [board.canvas.pointer.views]
            [board.connector.model :as model]
            [board.grid.state :as grid]
            [board.input.state]
            [board.object.state.upd :as upd]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [theme.state]
            [uni.flow :as flow]))

(flow/reg-sub ::moving-edge ::moving)

(defn- rect-of [db id] (when id (get-in (items/get-item db id) [:data :rect])))

(defn- reroute [db vk connector]
  (let [data (:data connector)]
    (model/route connector (rect-of db (:from-id data)) (rect-of db (:to-id data))
                 (flow/sub db :theme.state/theme (:file-id vk)))))

(defn edge-drag-update
  "Moves the run to the pointer, once it has gone 5px. Original: Mki (QGg, RGg)."
  [db vk id index page-xy]
  (let [{:keys [start moved?]} (::moving db)
        moved? (or moved? (<= 5 (js/Math.abs (- (:x page-xy) (:x start)))) (<= 5 (js/Math.abs (- (:y page-xy) (:y start)))))
        connector (items/get-item db id)
        edge (get-in connector [:data :edges index])]
    (if (and moved? connector edge)
      (let [pos (flow/sub db ::viewport/window->board-pos vk page-xy)
            g (flow/sub db ::grid/grid-size vk)
            snap #(* g (js/Math.round (/ % g)))
            pinned (if (:x edge) {:x (snap (:x pos))} {:y (snap (:y pos))})
            c (assoc-in connector [:data :edges index] pinned)]
        (-> (cond-> (assoc-in db [::moving :moved?] true)
              (not moved?) (tool/select-sec-tool {:type :move-edge :cursor (if (:x edge) "ew-resize" "ns-resize")}))
            (upd/update-object (reroute db vk c))))
      db)))

(defn edge-drag-finish
  "Original: Qki (UGg)."
  [db _vk id]
  (let [moved? (:moved? (::moving db))
        db (-> (dissoc db ::moving) (tool/unselect-sec-tool))]
    (if moved? (undo/reg-checkpoint db :selected-object-ids #{id} :operation :undo/move-edge) db)))

(defn start-drag!
  "A press on an edge handle. Original: hoh."
  [vk id index ^js e]
  (when (zero? (.-button e))
    (.stopPropagation e)
    (.preventDefault e)
    (let [handle-id (random-uuid)
          listeners (atom nil)
          page (fn [^js e] {:x (.-pageX e) :y (.-pageY e)})]
      (swap! flow/app-db assoc ::moving {:start (page e) :moved? false})
      (reset! listeners
              {"mousemove" (fn [^js e]
                             (flow/dispatch-sync :board.canvas.pointer.handle/run-action vk handle-id
                                                 [edge-drag-update vk id index (page e)] :quiet))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                             (flow/dispatch-sync :board.canvas.pointer.handle/finish vk handle-id
                                                 [edge-drag-finish vk id] nil)
                             ;; The handle machine ends its auto-pan on release (yVc).
                             (flow/dispatch :board.canvas.pointer.views/stop-auto-pan vk)))})
      (doseq [[t h] @listeners] (.addEventListener js/window t h)))))
