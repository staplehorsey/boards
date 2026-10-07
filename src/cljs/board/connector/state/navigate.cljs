(ns board.connector.state.navigate
  "Following a connector: with cmd/ctrl held or in pan mode, a press on a
  connector glides the view to its end farther from the view's center.
  Original: board.connector.state.navigate (qnh, rnh, snh;
  main.js:323540-323560, 495824-495827)."
  (:require [board.viewport.pan.state]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [red.keyboard]
            [board.present.api]
            [board.present.state]
            [uni.flow :as flow]))

(flow/reg-sub ::navigate-on-click?
              ;; Original: qnh (not while presenting).
              (fn [{:keys [defmod? pan-mode? presenting?]} _] (boolean (and (or defmod? pan-mode?) (not presenting?))))
              (fn [vk] {:defmod? [:red.keyboard/key-down? :defmod]
                        :pan-mode? [:board.viewport.pan.state/pan-mode? vk]
                        :presenting? [:board.present.api/presenting? vk]}))

(defn- end-point
  "The center of the object an end is attached to, or the end's position.
  Original: rnh."
  [db {:keys [file-id]} connector id-key pos-key]
  (let [id (get-in connector [:data id-key])
        r (when id (get-in db [:items file-id :woc :items id :data :rect]))]
    (if (rect/rect? r) (rect/center r) (get-in connector [:data pos-key]))))

(defn- distance [a b] (js/Math.hypot (- (:x a) (:x b)) (- (:y a) (:y b))))

(defn handle-nav-click
  "Original: snh."
  [db vk connector]
  (let [center (flow/sub db ::viewport/visible-canvas-center vk)
        ends (keep identity [(end-point db vk connector :from-id :from-pos)
                             (end-point db vk connector :to-id :to-pos)])]
    (if (seq ends)
      (viewport/animate db vk {:center (apply max-key #(distance center %) ends) :duration 250})
      db)))

(flow/reg-event ::handle-nav-click handle-nav-click)
