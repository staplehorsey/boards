(ns board.viewport.auto-pan.views
  "Panning the board while a drag holds the pointer near a viewport edge.
  While active, a tick runs every event-loop turn (every 100ms on boards
  with more than 100 objects). Original: board.viewport.auto-pan
  (main.js:238290-238337, 459018-459032)."
  (:require [board.viewport-data.state :as data]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(def ^:private edge 50)

(defn- auto-pan-state [db vk] (:auto-pan (flow/sub db :board.viewport-data.state/viewport-data vk)))

(defn- throttle-ms
  "Original: CNf."
  [db {:keys [file-id]}]
  (if (> (count (get-in db [:items file-id :woc :items])) 100) 100 0))

(defn pan-delta
  "The pan step for pointer `pos` (window coordinates) in viewport rect `r`:
  up to `speed` on each axis, scaled by how far into the 50px edge band the
  pointer is, and only toward the edge the pointer moved to since `start`.
  Original: DNf."
  [start pos speed r]
  (when (and pos r)
    (let [inner {:x (+ (:x r) edge) :y (+ (:y r) edge)
                 :width (- (:width r) (* 2 edge)) :height (- (:height r) (* 2 edge))}
          moved {:x (- (:x pos) (:x start)) :y (- (:y pos) (:y start))}
          axis (fn [k lo size]
                 (let [v (get pos k)
                       lo (get inner lo)
                       hi (+ lo (get inner size))
                       outside (cond (< v lo) (- lo v) (> v hi) (- v hi) :else 0)
                       factor (min 1 (/ outside edge))]
                   (when (pos? factor)
                     (let [step (* factor speed)
                           step (if (< v (+ lo (/ (get inner size) 2))) (- step) step)]
                       (when (= (js/Math.sign step) (js/Math.sign (get moved k)))
                         step)))))
          dx (axis :x :x :width)
          dy (axis :y :y :height)]
      (when (or dx dy) {:x (or dx 0) :y (or dy 0)}))))

(defn tick
  "Original: GNf."
  [db vk]
  (if-let [{:keys [prev-frame-time start-pos]} (auto-pan-state db vk)]
    (let [now (js/performance.now)
          speed (* (- now prev-frame-time) (flow/sub db ::viewport/zoom vk))
          delta (pan-delta start-pos @viewport/pointer-window-pos speed (flow/sub db ::viewport/viewport-rect vk))
          db (if delta (viewport/update-offset db vk delta) db)]
      (-> (data/update-viewport db vk assoc-in [:auto-pan :prev-frame-time] now)
          (flow/dispatch-delayed (throttle-ms db vk) ::tick vk :quiet)))
    db))

(flow/reg-event ::tick tick)

(defn start
  "Original: HNf."
  [db vk]
  (-> (data/update-viewport db vk assoc :auto-pan {:prev-frame-time (js/performance.now)
                                                   :start-pos @viewport/pointer-window-pos})
      (flow/dispatch-delayed 0 ::tick vk :quiet)))

(flow/reg-event ::start start)

(defn stop
  "Original: INf."
  [db vk]
  (data/update-viewport db vk dissoc :auto-pan))

(flow/reg-event ::stop stop)

(defn stop-if-running
  "Original: IV (:board.canvas.pointer.views/stop-auto-pan)."
  [db vk]
  (if (auto-pan-state db vk) (stop db vk) db))
