(ns board.canvas.pointer.touch
  "Touches as mouse events: a single touch is replayed as a mousedown,
  mousemove or mouseup on the touch's target, flagged :fromTouch, so mouse
  handlers serve both. Original: hOf with b3f, c3f and $2f (main.js:240115,
  460804).")

;; The touch events already converted, so a touch event that bubbles through
;; several handlers is converted once. Original: Uqe.
(defonce ^:private converted (js/WeakSet.))

;; Whether the touch event's default is prevented after its mouse event was
;; dispatched (which stops the browser's own mouse events and scrolling).
;; Original: fOf.
(defonce ^:private prevent-default? (atom true))

(defn allow-default!
  "Lets the browser handle the touch event being converted (to focus a text
  field, say). Original: gOf."
  []
  (reset! prevent-default? false))

(defn from-touch?
  "Whether mouse event `e` was made from a touch. Original: iOf."
  [^js e]
  (let [e (or (.-nativeEvent e) e)]
    (boolean (.-fromTouch e))))

(defn ->mouse!
  "Dispatches a mouse event of `type` for touch event `e` on its target:
  from the first touch of a touchstart or touchmove with one finger down, or
  of a touchend or touchcancel lifting the last one. Original: hOf."
  [type ^js e]
  (let [e (or (.-nativeEvent e) e)
        touches (.-touches e)
        changed (.-changedTouches e)
        kind (.-type e)
        one-down? (= 1 (.-length touches))
        last-up? (and (zero? (.-length touches)) (= 1 (.-length changed)))]
    (when (and (not (.has converted e))
               (or (and one-down? (#{"touchstart" "touchmove"} kind))
                   (and last-up? (#{"touchend" "touchcancel"} kind))))
      (let [touch (if one-down? (.item touches 0) (.item changed 0))
            mouse (js/MouseEvent. type #js {:metaKey (.-metaKey e) :clientX (.-clientX touch)
                                            :shiftKey (.-shiftKey e) :altKey (.-altKey e)
                                            :ctrlKey (.-ctrlKey e) :screenX (.-screenX touch)
                                            :screenY (.-screenY touch) :cancelable true
                                            :bubbles true :view js/window :clientY (.-clientY touch)})]
        (set! (.-fromTouch mouse) true)
        (.add converted e)
        (reset! prevent-default? true)
        (.dispatchEvent (.-target e) mouse)
        (when @prevent-default? (.preventDefault e))))))
