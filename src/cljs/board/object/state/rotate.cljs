(ns board.object.state.rotate
  "Turning objects a quarter turn. Original: board.object.state.rotate
  (ZFg, Wwb; main.js:306572-306585).
  TODO(port): keeping a rotated object's position inside its parent (YFg)
  and fixed-height objects (GHc)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(defn- swap-size
  "`r` with its width and height swapped about its centre. Original: bZa."
  [{:keys [x y width height] :as r}]
  (assoc r :width height :height width :x (- (+ x (/ width 2)) (/ height 2)) :y (- (+ y (/ height 2)) (/ width 2))))

(defn turned
  "`object` a quarter turn clockwise (back to 0 after 270). Original: Wwb."
  [object]
  (let [angle (get-in object [:data :angle] 0)]
    (cond-> (-> object
                (update-in [:data :rect] swap-size)
                (assoc-in [:data :angle] (if (<= 270 angle) 0 (+ 90 angle))))
      (get-in object [:data :ideal-size])
      (update-in [:data :ideal-size] (fn [{:keys [width height] :as s}] (assoc s :width height :height width))))))

(defn rotate
  "Turns the selected objects. Original: ZFg."
  [db vk]
  (let [ctx (placeholder/render-context db (:file-id vk))]
    (-> (reduce (fn [db o] (upd/update-object db (render/render-object (turned o) ctx)))
                db (flow/sub db ::selection/selected-objects vk))
        (undo/reg-checkpoint :operation :undo/rotate))))

(flow/reg-event ::rotate rotate)
