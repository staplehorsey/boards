(ns board.viewport.scrollbar.views
  "The board's scrollbars: a thumb along the right edge and one along the
  bottom, each shown when the content reaches past the view that way, and
  dragged to pan. Original: board.viewport.scrollbar.views (T1h, U1h, V1h,
  W1h; main.js:343124-343211)."
  (:require [board.viewport.scrollbar.state :as state]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [reagent.core :as r]
            [uni.core :refer [cx]]
            [uni.flow :as flow :refer [<sub]]))

;; The thumb's look. Original: S1h.
(def ^:private thumb-class
  "us-0ae97812 us-aece5cd2 us-eb80238e us-193fa91d us-100b051a us-7103ac64 us-8dca7c37 us-0011422f us-29a0b051 us-2f32db7d")

(defn- page-pos [^js e] {:x (.-pageX e) :y (.-pageY e)})

(defn- thumb
  "A thumb along `orientation`; dragging it moves the view by the board
  distance the pointer covers on the track. Original: T1h."
  [vk orientation class]
  (r/with-let [stop (atom nil)
               stop! (fn []
                       (flow/dispatch ::state/clear-dragging-state vk)
                       (when-let [f @stop] (f) (reset! stop nil)))
               move! (fn [start-offset start-pointer ^js e]
                       (let [db @flow/app-db
                             p (page-pos e)
                             delta (case orientation
                                     :horizontal (- (:x p) (:x start-pointer))
                                     :vertical (- (:y p) (:y start-pointer)))
                             visible (flow/sub db ::viewport/visible-canvas-rect vk)
                             content (:content-rect (flow/sub db ::state/dragging-state vk))
                             size (flow/sub db ::viewport/viewport-size vk)
                             thumb-size (flow/sub db ::state/thumb-size vk orientation)
                             [content-len visible-len view-len] (case orientation
                                                                  :horizontal [(:width content) (:width visible) (:width size)]
                                                                  :vertical [(:height content) (:height visible) (:height size)])
                             track (- view-len 30 thumb-size)
                             moved (* delta (if (pos? track) (/ (- content-len visible-len) track) 0))
                             target (case orientation
                                      :horizontal {:x (+ (:x start-offset) moved) :y (:y start-offset)}
                                      :vertical {:x (:x start-offset) :y (+ (:y start-offset) moved)})]
                         ;; The offset stays within the content (xZa).
                         (flow/dispatch-sync ::viewport/set-offset vk
                                             {:x (rect/clamp (:x target) (rect/left content) (rect/right content))
                                              :y (rect/clamp (:y target) (rect/top content) (rect/bottom content))}
                                             :quiet)))
               down! (fn [^js e]
                       (let [db @flow/app-db
                             visible (flow/sub db ::viewport/visible-canvas-rect vk)
                             content (flow/sub db ::state/scrollable-content-rect vk)
                             start-offset (flow/sub db ::viewport/stage-offset vk)
                             start-pointer (page-pos e)
                             on-move (partial move! start-offset start-pointer)
                             on-up (fn [] (stop!))]
                         (flow/dispatch-sync ::state/set-dragging-state vk
                                             {:orientation orientation
                                              :thumb-size (flow/sub db ::state/thumb-size vk orientation)
                                              :content-rect (rect/bounding-rect [content visible])})
                         (.addEventListener js/window "pointermove" on-move)
                         (.addEventListener js/window "pointerup" on-up)
                         (reset! stop (fn []
                                        (.removeEventListener js/window "pointermove" on-move)
                                        (.removeEventListener js/window "pointerup" on-up)))))]
    (let [size (<sub ::state/thumb-size vk orientation)
          position (<sub ::state/thumb-position vk orientation)]
      [:div {:class (cx thumb-class class)
             :style (case orientation
                      :horizontal {:width size :left position}
                      :vertical {:height size :top position})
             :on-pointer-down down!}])
    (finally (stop!))))

(defn scrollbars
  "The right and bottom scrollbars. Original: W1h with U1h, V1h."
  [vk]
  [:<>
   (when (<sub ::state/scrollbar-visible? vk :vertical)
     ^{:key "vertical"} [thumb vk :vertical "us-1cd1a0cd us-f3590298"])
   (when (<sub ::state/scrollbar-visible? vk :horizontal)
     ^{:key "horizontal"} [thumb vk :horizontal "us-97216266 us-f885ac01"])])
