(ns board.canvas.views.touch
  "Touch and Safari gesture handlers on the viewport: one finger pans when
  the view is in pan mode, two fingers pan (once they have moved 40px) or
  pinch-zoom (once the scale has changed by 0.2), and a Safari pinch is a
  gesture. Original: the ZP handler map in C6h (BS tPd NV Ere k9i l9i m9i),
  I$g, N$g, O$g, P$g and M$g (main.js:317761-317827, 344885)."
  (:require [app.context-menu.state]
            [board.canvas.pointer.touch :as touch]
            [board.canvas.pointer.views :as pointer]
            [board.canvas.state.overlay :as overlay]
            [board.canvas.views.wheel :as wheel]
            [board.present.api]
            [board.viewport.pan.state :as pan]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

;; The touch in progress. Original: E$g, with
;; :origin (Fi), :touch (S3h), :start-zoom ($3h), :travel (b4h), :touching? (xS)
;; and :mode (c4h, :zoom or :pan once decided).
(defonce ^:private touch-state (atom nil))

(defn- page-pos
  "Original: Er."
  [^js touch]
  (when touch {:x (.-pageX touch) :y (.-pageY touch)}))

(defn- find-touch
  "The touch of `touches` with `identifier`. Original: J$g."
  [^js touches identifier]
  (loop [i 0]
    (when (< i (.-length touches))
      (let [t (.item touches i)]
        (if (= (.-identifier t) identifier) t (recur (inc i)))))))

(defn- on-touch-start
  "Original: I$g."
  [vk ^js e]
  (let [active (.-activeElement js/document)]
    (when (and active (not= active (.-target e)) (= "INPUT" (.-tagName active)))
      (.blur active)))
  (let [touch (.item (.-touches e) 0)]
    (reset! touch-state {:origin (page-pos touch) :touch touch
                         :start-zoom (flow/sub @flow/app-db ::viewport/zoom vk)
                         :travel 0 :touching? true})))

(defn- gesture-mode
  "Decides what a two-finger move is, from the distance travelled and the
  change of scale: a zoom once the scale is 0.2 off, else a pan after 40px.
  Original: M$g."
  [{:keys [mode travel]} {:keys [x y]} scale]
  (let [travel (+ travel (js/Math.abs x) (js/Math.abs y))
        change (when scale (js/Math.abs (- 1 scale)))]
    {:mode (or mode (cond (and (some? change) (< 0.2 change)) :zoom (< 40 travel) :pan))
     :travel travel}))

(defn- on-touch-move
  "Original: N$g."
  [vk ^js e]
  (let [db @flow/app-db
        touches (.-touches e)
        n (.-length touches)
        one? (= 1 n)
        two? (= 2 n)
        before @touch-state
        first-touch (or (:touch before) (when (pos? n) (.item touches 0)))
        current (when first-touch (find-touch touches (.-identifier first-touch)))
        pan-mode? (flow/sub db :board.viewport.pan.state/pan-mode? vk)
        single-pan? (and one? pan-mode?)]
    ;; A second finger on a board that isn't panning starts touch panning,
    ;; and cancels what the first finger started.
    (when (and two? (not pan-mode?))
      (flow/dispatch-sync ::pan/set-touch-pan-mode true)
      (pointer/touch-pan! vk))
    (swap! touch-state assoc :touch current)
    (when (and before current (or two? single-pan?))
      (let [from (page-pos first-touch)
            to (page-pos current)
            delta {:x (- (:x from) (:x to)) :y (- (:y from) (:y to))}
            scale (.-scale e)
            zoom (flow/sub db ::viewport/zoom vk)
            {:keys [mode] :as decided} (when two? (gesture-mode before delta scale))
            new-zoom (if (and scale two? (= :zoom mode))
                       (let [z (viewport/clamp-zoom (/ (:start-zoom before) scale))]
                         (when (not= z zoom)
                           (flow/dispatch-sync ::viewport/update-zoom vk z
                                               (flow/sub db ::viewport/window->board-pos vk from)))
                         z)
                       zoom)]
        (swap! touch-state merge decided)
        (when (or (= :pan mode) single-pan?)
          (flow/dispatch-sync ::viewport/update-offset vk {:x (* (:x delta) new-zoom) :y (* (:y delta) new-zoom)}))
        true))))

(defn- on-touch-end
  "Once the last finger is up, ends touch panning. Original: O$g."
  [^js e]
  (when (zero? (.. e -touches -length))
    (reset! touch-state nil)
    (flow/dispatch-sync ::pan/set-touch-pan-mode false)))

(defn- on-gesture
  "A Safari pinch, unless touches are doing it. Original: P$g."
  [vk ^js e]
  (when-not (:touching? @touch-state)
    (when (= "gesturestart" (.-type e))
      (reset! touch-state {:start-zoom (flow/sub @flow/app-db ::viewport/zoom vk)}))
    (flow/dispatch-sync ::viewport/update-zoom vk (/ (:start-zoom @touch-state) (.-scale e))
                        (flow/sub @flow/app-db ::viewport/pointer-pos vk))
    (.preventDefault e)))

(defn- handlers
  "Event name -> [handler passive?]."
  [vk]
  {"touchstart" [#(on-touch-start vk %) true]
   "touchmove" [#(on-touch-move vk %) true]
   "touchend" [on-touch-end true]
   "touchcancel" [on-touch-end true]
   "gesturestart" [#(on-gesture vk %) false]
   "gesturechange" [#(on-gesture vk %) false]
   "gestureend" [#(on-gesture vk %) false]})

(defn- presenting-pan?
  "Whether touches pan the view while presenting: the presentation is bigger
  than the screen, or unbounded. Original: PLc."
  [db vk]
  (and (flow/sub db :board.present.api/presenting? vk)
       (let [bounds (flow/sub db ::viewport/constrain-viewport-rect vk)]
         (or (nil? bounds)
             (let [{:keys [width height]} (flow/sub db ::viewport/viewport-rect vk)
                   zoom (flow/sub db ::viewport/zoom vk)]
               (or (< (js/Math.round (* width zoom)) (:width bounds))
                   (< (js/Math.round (* height zoom)) (:height bounds))))))))

(defn- overlay-touch-start
  "On the canvas overlay, a touch pans where presses pan, and else presses.
  Original: weh."
  [vk ^js e]
  (if (flow/sub @flow/app-db ::overlay/pan-on-press? vk)
    (do (when (presenting-pan? @flow/app-db vk) (on-touch-start vk e))
        (.preventDefault e)
        (.stopPropagation e))
    (do (flow/dispatch :app.context-menu.state/hide-menu)
        (touch/->mouse! "mousedown" e))))

(defn- overlay-touch-move
  "Original: xeh."
  [vk ^js e]
  (if (on-touch-move vk e)
    (do (.preventDefault e) (.stopPropagation e))
    (touch/->mouse! "mousemove" e)))

(defn- overlay-touch-end
  "Original: yeh."
  [^js e]
  (on-touch-end e)
  (touch/->mouse! "mouseup" e))

(defn listen-overlay!
  "Listens for touches on the canvas overlay `node`, as mouse events. Returns
  the function that stops. Original: the handlers ZP gets in Ieh."
  [^js node vk]
  (let [hs {"touchstart" #(overlay-touch-start vk %)
            "touchmove" #(overlay-touch-move vk %)
            "touchend" overlay-touch-end
            "touchcancel" overlay-touch-end}
        opts #js {:passive false}]
    (doseq [[t h] hs] (.addEventListener node t h opts))
    (fn [] (doseq [[t h] hs] (.removeEventListener node t h opts)))))

(defonce ^:private refs (atom {}))

(defn viewport-ref
  "A ref callback for the viewport element: the wheel (see
  board.canvas.views.wheel) and these touch and gesture listeners, one per
  viewport so it stays the same across renders."
  [vk]
  (let [k (:viewport-id vk)]
    (or (get @refs k)
        (let [el (atom nil)
              wheel-ref (wheel/wheel-ref vk)
              hs (handlers vk)
              ref (fn [node]
                    (when-let [old @el]
                      (doseq [[t [h passive?]] hs] (.removeEventListener old t h #js {:passive passive?})))
                    (reset! el node)
                    (when node
                      (doseq [[t [h passive?]] hs] (.addEventListener node t h #js {:passive passive?})))
                    (wheel-ref node))]
          (swap! refs assoc k ref)
          ref))))
