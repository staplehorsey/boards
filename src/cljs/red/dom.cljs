(ns red.dom
  "DOM helpers.")

(defn bounding-rect
  "The element's viewport rectangle as {:x :y :width :height}."
  [^js el]
  (when el
    (let [r (.getBoundingClientRect el)]
      {:x (.-left r) :y (.-top r) :width (.-width r) :height (.-height r)})))

(defn inset-rect
  "Shrinks a rect by {:x :y} on each side, never below zero size."
  [{:keys [x y width height] :as rect} {dx :x dy :y}]
  (assoc rect :x (+ x dx) :y (+ y dy) :width (max 0 (- width (* 2 dx))) :height (max 0 (- height (* 2 dy)))))

(defn closest [^js el selector] (when el (.closest el selector)))

(defn event-pos
  "Page position of a mouse or touch event."
  [^js e]
  (when e
    (let [p (if (.-pageX e) e (some-> (.-touches e) (aget 0)))]
      (when p {:x (.-pageX p) :y (.-pageY p)}))))

(defn escape-key? [^js e] (= "Escape" (.-key e)))

;; True while a pointer button is held anywhere (focus from clicks shows no tooltip).
(defonce ^:private pointer-is-down (atom false))
(defn pointer-down? [] @pointer-is-down)
(defonce ^:private _pointer-tracking
  (do (.addEventListener js/window "pointerdown" #(reset! pointer-is-down true) true)
      (.addEventListener js/window "pointerup" #(reset! pointer-is-down false) true)
      true))
