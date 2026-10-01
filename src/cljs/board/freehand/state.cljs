(ns board.freehand.state
  "The freehand drawing tool: each press-drag-release draws a stroke; the
  tool stays active until escape. Original: a6 and board.freehand.state
  (draw-start, draw-move, draw-finish; main.js:490290-490400).
  TODO(port): the freehand toolbar (pen, marker, lasso, eraser, colors),
  the stroke preview while drawing, pressure."
  (:require [app.transit :as transit]
            [board.freehand.model :as model]
            [board.object.state.default-style :as default-style]
            [board.object.state.upd :as upd]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state]
            [items.state.select]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :freehand [k]
  {:key k :type :freehand :icon :pen-outline-20 :tooltip "Freehand drawing" :shortcut ["H"] :no-object-select? true})

(def ^:private cursors
  {:freehand/pen "url('/s/images/cursor-freehand-pen_f9521a8218c7b0cf81781c109ca52763.svg') 2 20, crosshair"
   :freehand/marker "url('/s/images/cursor-freehand-marker_3607715948f248f2bbc119efb08cfaf1.svg') 2 20, crosshair"})

(flow/reg-event ::select-freehand-tool
                (fn [db & [kind]]
                  (let [kind (or kind :freehand/pen)]
                    (tool/select-pri-tool db :freehand :freehand-type kind :cursor (cursors kind)))))

(defn draw-start
  "Original: draw-start."
  [db _vk pos]
  (assoc db ::drawing {:points [pos]}))

(defn draw-move
  "Original: draw-move."
  [db _vk pos]
  (if (::drawing db) (update-in db [::drawing :points] conj pos) db))

(defn draw-finish
  "Adds the stroke. Original: draw-finish."
  [db {:keys [file-id]}]
  (if-let [{:keys [points]} (::drawing db)]
    (let [db (dissoc db ::drawing)
          kind (if (= :freehand/marker (:freehand-type (tool/active-pri-tool db))) :marker :pen)]
      (if (< (count points) 2)
        db
        (let [index (get-in db [:items file-id :woc :object-index])
              data (assoc (model/stroke-object-data points kind :blue (flow/sub db :theme.state/theme file-id))
                          :order (vindex/key-at-end (or index (vindex/empty-index))))
              stroke {:item-id (random-uuid) :parent-id file-id :item-type :object :created (transit/now) :data data}]
          (-> (upd/update-object db stroke)
              (undo/reg-checkpoint :operation :undo/add)
              (default-style/save-default-style [stroke])))))
    db))

(defn init-used-colors
  "Remembers the colors the board's pen and marker strokes use, for the
  toolbar's color row. Original: DPg."
  [db]
  (let [board-id (flow/sub db :items.state.select/item-id)
        by-type (group-by #(get-in % [:data :style :type])
                          (filter #(= :freehand (get-in % [:data :object-type]))
                                  (vals (flow/sub db :items.state/parent-children board-id))))
        colors #(set (map (fn [o] (or (get-in o [:data :style :color]) :default)) (by-type %)))]
    (update-in db [:items board-id :woc]
               #(-> % (assoc-in [:freehand/pen :used-colors] (colors :pen))
                    (assoc-in [:freehand/marker :used-colors] (colors :marker))))))

(flow/reg-event ::init-used-colors init-used-colors)

(flow/reg-sub ::used-colors
              ;; TODO(port): the active color (picker colors, active-color).
              (fn [woc freehand-type] (get-in woc [freehand-type :used-colors]))
              (fn [_] [:items.state/parent-woc [:items.state.select/item-id]]))

(flow/reg-event ::draw-start draw-start)
(flow/reg-event ::draw-move draw-move)
(flow/reg-event ::draw-finish draw-finish)

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)} :precise? true))

(defn start-drawing!
  "A press with the freehand tool."
  [vk ^js e]
  (when (zero? (.-button e))
    (let [listeners (atom nil)]
      (flow/dispatch-sync ::draw-start vk (board-pos vk e))
      (reset! listeners
              ;; Pointer events carry fractional positions; mouse events are whole pixels.
              {"pointermove" (fn [^js e] (flow/dispatch-sync ::draw-move vk (board-pos vk e)))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                             (flow/dispatch-sync ::draw-finish vk)))})
      (doseq [[t h] @listeners] (.addEventListener js/window t h))
      (.stopPropagation e)
      nil)))

(defmethod tool-views/tool-mouse-down :freehand [_ vk e] (start-drawing! vk e))
