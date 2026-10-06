(ns board.image.crop.views
  "Cropping an image: the whole picture dimmed over the board, the crop rect
  bright with handles on its corners and edges (drag a handle to resize, the
  inside to move), and a bar with Apply, Reset and Cancel; Enter applies and
  Escape cancels. Original: the crop handles and move area of the image
  editor (crop-handle-*, crop-move-area; main.js:318577) and
  board.image.crop.state.
  Freeform and Square keep the crop's shape (the original's presets), Reset
  crop covers the whole picture, Done applies.
  The handles are a few pixels wide whatever the zoom; arrow keys nudge the
  crop (Shift for larger steps)."
  (:require [board.attachment.model :as model]
            [board.image.crop.editing :as editing]
            [board.image.crop.state :as state]
            [board.viewport.state :as viewport]
            [items.state]
            [red.keyboard.views :as kb]
            [uni.flow :as flow :refer [<sub]]))

(defn- picture-url [object] (get-in (model/attachment object) [:metadata :thumbnail-url]))

(def ^:private handles
  "id, the corner or edge's place in the rect (fractions) and what it moves."
  [[:nw 0 0 #{:l :t} "nwse-resize"] [:n 0.5 0 #{:t} "ns-resize"] [:ne 1 0 #{:r :t} "nesw-resize"]
   [:e 1 0.5 #{:r} "ew-resize"] [:se 1 1 #{:r :b} "nwse-resize"] [:s 0.5 1 #{:b} "ns-resize"]
   [:sw 0 1 #{:l :b} "nesw-resize"] [:w 0 0.5 #{:l} "ew-resize"]])

(defn- moved
  "`rect` with the sides `sides` (or all of it, for :move) moved by `dx`, `dy`."
  [rect sides dx dy]
  (if (= sides :move)
    (assoc rect :x (+ (:x rect) dx) :y (+ (:y rect) dy))
    (let [{:keys [x y width height]} rect
          [x width] (cond (sides :l) [(+ x dx) (- width dx)] (sides :r) [x (+ width dx)] :else [x width])
          [y height] (cond (sides :t) [(+ y dy) (- height dy)] (sides :b) [y (+ height dy)] :else [y height])]
      {:x x :y y :width width :height height})))

(defn- start-drag!
  "Follows the pointer from `e` until it is released, moving the crop rect's
  `sides` by what it moves (in board units: `scale` of them to a pixel)."
  [^js e rect sides scale]
  (.preventDefault e)
  (.stopPropagation e)
  (let [sx (.-clientX e) sy (.-clientY e)
        move (fn [^js m]
               (let [r (moved rect sides (* scale (- (.-clientX m) sx)) (* scale (- (.-clientY m) sy)))
                     ;; A side dragged past the other one stops there.
                     r (cond-> r (< (:width r) state/min-size) (assoc :width state/min-size :x (if (and (set? sides) (sides :l)) (- (+ (:x rect) (:width rect)) state/min-size) (:x r)))
                               (< (:height r) state/min-size) (assoc :height state/min-size :y (if (and (set? sides) (sides :t)) (- (+ (:y rect) (:height rect)) state/min-size) (:y r))))]
                 (flow/dispatch-sync ::state/set-rect r (if (set? sides) sides :move))))
        done (fn done [_]
               (js/window.removeEventListener "mousemove" move)
               (js/window.removeEventListener "mouseup" done))]
    (js/window.addEventListener "mousemove" move)
    (js/window.addEventListener "mouseup" done)))

(defn overlay
  "The crop's picture, mask and handles, in the board's SVG layer."
  [{:keys [file-id] :as vk}]
  (when (<sub ::editing/editing-image? vk)
    (let [{:keys [object-id full rect]} (<sub ::editing/editing)
          object (<sub :items.state/item file-id object-id)
          scale (<sub ::viewport/zoom vk)
          url (some-> object picture-url)
          {:keys [x y width height]} rect
          hs (* 5 scale)]
      (when url
        [:g {:data-wc "crop-overlay" :pointer-events :none}
         ;; The whole picture, dimmed; the crop's part of it bright.
         [:clipPath {:id "crop-rect-clip"} [:rect {:x x :y y :width width :height height}]]
         [:image {:x (:x full) :y (:y full) :width (:width full) :height (:height full) :xlink-href url :opacity 0.35
                  :preserve-aspect-ratio "none"}]
         [:image {:x (:x full) :y (:y full) :width (:width full) :height (:height full) :xlink-href url
                  :preserve-aspect-ratio "none" :clip-path "url(#crop-rect-clip)"}]
         [:rect {:x x :y y :width width :height height :fill :none :stroke "#8b5cf6" :stroke-width (* 2 scale)}]
         ;; The inside moves the crop.
         [:rect {:data-wc "crop-move-area" :x x :y y :width width :height height :fill "transparent"
                 :pointer-events :all :cursor :move
                 :on-mouse-down #(start-drag! % rect :move scale)}]
         (for [[id fx fy sides cursor] handles]
           ^{:key (name id)}
           [:rect {:data-wc (str "crop-handle-" (name id))
                   :x (- (+ x (* fx width)) hs) :y (- (+ y (* fy height)) hs) :width (* 2 hs) :height (* 2 hs)
                   :fill "#fff" :stroke "#8b5cf6" :stroke-width scale :pointer-events :all :cursor cursor
                   :on-mouse-down #(start-drag! % rect sides scale)}])]))))

(defn- bar-button [attrs & children]
  (into [:button (merge {:type :button
                         :style {:font "inherit" :padding "4px 10px" :border-radius "4px" :cursor "pointer"
                                 :border "1px solid rgba(128,128,128,.5)" :background "transparent" :color "inherit"}}
                        attrs)]
        children))

(defn bar
  "Apply, Reset and Cancel, and the keys: Enter, Escape and the arrows."
  [vk]
  (when (<sub ::editing/editing-image? vk)
    (let [{:keys [rect ratio]} (<sub ::editing/editing)
          nudge (fn [dx dy shift?]
                  (let [step (if shift? 10 1)]
                    (flow/dispatch-sync ::state/set-rect (assoc rect :x (+ (:x rect) (* step dx)) :y (+ (:y rect) (* step dy))))
                    true))]
      [:div {:data-wc "crop-bar" :role :status
             :style {:position :absolute :top "64px" :left "50%" :transform "translateX(-50%)" :z-index 20
                     :display :flex :gap "10px" :align-items :center :padding "8px 12px"
                     :border-radius "8px" :background "Canvas" :color "CanvasText"
                     :box-shadow "0 2px 12px rgba(0,0,0,.25)" :pointer-events :auto :font-size "14px"}
             :on-mouse-down #(.stopPropagation %)}
       [kb/bindings {"enter" (fn [] (flow/dispatch-sync ::state/apply-crop) true)
                     "esc" (fn [] (flow/dispatch-sync ::state/close-editing-image) true)
                     "left" #(nudge -1 0 false) "right" #(nudge 1 0 false) "up" #(nudge 0 -1 false) "down" #(nudge 0 1 false)
                     "shift-left" #(nudge -1 0 true) "shift-right" #(nudge 1 0 true)
                     "shift-up" #(nudge 0 -1 true) "shift-down" #(nudge 0 1 true)}
        :modal? true]
       [:strong "Crop"]
       ;; The original's presets: Freeform and Square.
       [bar-button {:data-wc :crop-freeform :aria-pressed (nil? ratio)
                    :style {:font "inherit" :padding "4px 10px" :border-radius "4px" :cursor "pointer" :color "inherit"
                            :border "1px solid rgba(128,128,128,.5)"
                            :background (if (nil? ratio) "rgba(139,92,246,.25)" "transparent")}
                    :on-click #(flow/dispatch ::state/set-ratio nil)} "Freeform"]
       [bar-button {:data-wc :crop-square :aria-pressed (= 1 ratio)
                    :style {:font "inherit" :padding "4px 10px" :border-radius "4px" :cursor "pointer" :color "inherit"
                            :border "1px solid rgba(128,128,128,.5)"
                            :background (if (= 1 ratio) "rgba(139,92,246,.25)" "transparent")}
                    :on-click #(flow/dispatch ::state/set-ratio 1)} "Square"]
       [bar-button {:data-wc :crop-reset :on-click #(flow/dispatch ::state/reset-crop)} "Reset crop"]
       [bar-button {:data-wc :crop-apply :on-click #(flow/dispatch ::state/apply-crop)} "Done"]
       [bar-button {:data-wc :crop-cancel :on-click #(flow/dispatch ::state/close-editing-image)} "Cancel"]])))
