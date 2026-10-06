(ns board.viewport.zoom
  "Zoom mode: while z (zoom in) or alt-z (zoom out) is held, a click on the
  canvas zooms to that point and a drag zooms to the dragged rectangle; the
  right button does the opposite. Original: yff and xff (main.js:238036-238110),
  with the rff and sff handlers."
  (:require [app.api]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [red.react :as react]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(defn- event-board-pos
  "Where the pointer event is on the board. Original: Y0."
  [vk ^js e]
  (<sub ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)}))

(defn- normalized
  "The rect between two corners, whichever way it was dragged. Original: kZa."
  [{x1 :x y1 :y} {x2 :x y2 :y}]
  {:x (min x1 x2) :y (min y1 y2) :width (js/Math.abs (- x2 x1)) :height (js/Math.abs (- y2 y1))})

(defn- zoom-in!
  "A click zooms in on the point; a drag of at least 3 by 3 zooms to its rect. Original: rff."
  [vk start end drag point]
  (if (and start end (<= 3 (:width drag)) (<= 3 (:height drag)))
    (flow/dispatch ::viewport/zoom-to-rect vk drag)
    (flow/dispatch ::viewport/zoom-in vk point)))

(defn- zoom-out!
  "Zooms out around the point, and centers the dragged rect if there was a drag. Original: sff."
  [vk start end drag point]
  (flow/dispatch-sync ::viewport/zoom-out vk point)
  (when (and start end)
    (let [visible (flow/sub @flow/app-db ::viewport/visible-canvas-rect vk)
          center (rect/center drag)]
      (flow/dispatch ::viewport/set-offset vk {:x (- (:x center) (/ (:width visible) 2))
                                               :y (- (:y center) (/ (:height visible) 2))}))))

(defn- overlay
  "Original: xff. `mode` is :in or :out."
  [vk mode]
  (let [start (react/use-ref nil)
        [dragging set-dragging!] (react/use-state nil)
        buttons (react/use-ref [])
        [held set-held!] (react/use-state [])
        end (react/use-ref nil)
        set-buttons! (fn [bs] (set! (.-current buttons) bs) (set-held! bs))
        ;; The right button does the opposite of the key held.
        action (if (= 2 (last held))
                 (if (= :in mode) :out :in)
                 mode)
        stop! (fn [^js e] (.preventDefault e) (.stopPropagation e))]
    ;; Leaving the window ends the mode. Original: the blur listener (fr / tff).
    (react/use-effect
     (fn []
       (let [off #(flow/dispatch ::viewport/set-zoom-mode nil :quiet)]
         (.addEventListener js/window "blur" off false)
         #(.removeEventListener js/window "blur" off false)))
     #js [])
    [:div {:class (cx (css :position :absolute :top 0 :left 0 :width "100%" :height "100%")
                      (if (= :in action) (css :cursor :zoom-in) (css :cursor :zoom-out)))
           :data-wc "zoom-mode-overlay"
           :on-mouse-down (fn [^js e]
                            (stop! e)
                            (when-not (.-current start) (set! (.-current start) (event-board-pos vk e)))
                            (set-buttons! (conj (.-current buttons) (.-button e))))
           :on-context-menu #(.preventDefault %)
           :on-mouse-move (fn [^js e]
                            (when (zero? (.-buttons e))
                              (set-buttons! [])
                              (set! (.-current start) nil)
                              (set! (.-current end) nil)
                              (set-dragging! nil))
                            (when (.-current start)
                              (set! (.-current end) (event-board-pos vk e))
                              (set-dragging! (normalized (.-current start) (.-current end)))))
           :on-mouse-up (fn [^js e]
                          (stop! e)
                          (when (<= (count (.-current buttons)) 1)
                            (let [s (.-current start)
                                  t (.-current end)
                                  drag (when (and s t) (normalized s t))
                                  point (event-board-pos vk e)]
                              (if (= :in action)
                                (zoom-in! vk s t drag point)
                                (zoom-out! vk s t drag point))
                              (set! (.-current start) nil)
                              (set! (.-current end) nil)
                              (set-dragging! nil)))
                          (set-buttons! (vec (remove #{(.-button e)} (.-current buttons)))))}
     (when dragging
       (let [r (<sub ::viewport/board->viewport-rect vk dragging)]
         [:div {:class (css :position :absolute :background-color "#b571eb33")
                :style {:left (:x r) :top (:y r) :width (:width r) :height (:height r)}}]))]))

(defn zoom-overlay
  "Shown while the zoom mode is on. Original: yff."
  [vk]
  (when-let [mode (<sub ::viewport/zoom-mode)]
    (when (<sub :app.api/logged-in?)
      [:f> overlay vk mode])))
