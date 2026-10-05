(ns board.resize.state.info
  "The resize in progress per viewport, and the edges it moves. Original:
  board.resize.state.info (P1c, R1c, T1c, U1c; main.js:214755-214782,
  446406-446420)."
  (:require [board.selection.state]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(defn resize-info
  "{:viewport-key :objects :nested :sel-rect :horiz :vert :start-pos
  :prev-pos :alignment-snap-points :spacing-snap-points :new-sel-rect}."
  [db vk]
  (get-in db [::resize-info (:viewport-id vk)]))

(defn set-resize-info [db vk info] (assoc-in db [::resize-info (:viewport-id vk)] info))
(defn update-resize-info [db vk f & args] (apply update-in db [::resize-info (:viewport-id vk)] f args))
(defn clear-resize-info [db vk] (update db ::resize-info dissoc (:viewport-id vk)))
(defn any-resize? [db] (boolean (seq (::resize-info db))))

(flow/reg-sub ::resize-info (fn [db vk] (resize-info db vk)))

(flow/reg-sub ::board-resize-edges
              ;; Original: R1c, the moved edges of the resized bounds.
              (fn [db vk]
                (when-let [{:keys [horiz vert]} (resize-info db vk)]
                  (let [b (flow/sub db :board.selection.state/selected-objects-bounds vk)]
                    (cond-> {:rect b}
                      (= :left horiz) (assoc :x (rect/left b))
                      (= :right horiz) (assoc :x (rect/right b))
                      (= :top vert) (assoc :y (rect/top b))
                      (= :bottom vert) (assoc :y (rect/bottom b)))))))

(flow/reg-sub ::resize-edges (fn [db vk] (flow/sub db ::board-resize-edges vk)))
(flow/reg-sub ::resizing? (fn [db vk] (some? (resize-info db vk))))
