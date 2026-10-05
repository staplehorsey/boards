(ns board.object.state.rotate
  "Turning objects a quarter turn. Original: board.object.state.rotate
  (ZFg, YFg, Wwb; main.js:306563-306585)."
  (:require [board.object.model :as model]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.undo.checkpoint.state :as checkpoint]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(defn- rect-before-turns
  "The rect object `id` had before the last turn, when the latest checkpoints
  only turned (or flipped) it, so turning it round comes back exactly.
  Original: YFg/XFg."
  [db id]
  (let [latest (->> (rseq (or (flow/sub db ::checkpoint/checkpoints false) []))
                    (take-while #(= #{id} (set (map :item-id (:changes %)))))
                    (drop-while #(= :undo/flip (:operation %)))
                    (take-while #(= :undo/rotate (:operation %)))
                    first)]
    (when-let [{:keys [x y width height]}
               (some (fn [c] (when (= id (:item-id c)) (get-in c [:revert :data :rect]))) (:changes latest))]
      ;; Original: tx with Sq.
      {:x (js/Math.floor x) :y (js/Math.floor y) :width (js/Math.ceil width) :height (js/Math.ceil height)})))

(defn rotate
  "Turns the selected objects. Original: ZFg."
  [db vk]
  (let [ctx (placeholder/render-context db (:file-id vk))
        objects (flow/sub db ::selection/selected-objects vk)
        before (when (= 1 (count objects)) (rect-before-turns db (:item-id (first objects))))]
    (-> (reduce (fn [db o]
                  (let [o (model/turned (model/fill-ideal-height o))]
                    (upd/update-object db (render/render-object (cond-> o before (assoc-in [:data :rect] before)) ctx))))
                db objects)
        (undo/reg-checkpoint :operation :undo/rotate))))

(flow/reg-event ::rotate rotate)
