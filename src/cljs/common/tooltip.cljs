(ns common.tooltip
  "Hover tooltips. `tooltip` wraps a single hiccup child, adding
  data-tooltip-id (and aria-description for plain-text tips) to it, plus hover
  and focus handlers. Only one tooltip shows at a time: `current` holds it and
  the tooltip layer (tooltip-layer, mounted once near the root) renders it.

      [tooltip {:tooltip \"Close sidebar\" :shortcut \"defmod-e\" :alignment :bottom}
       [:div {:class …} [:button …]]]

  Original: the tooltip functions around main.js:221626-221880 (no namespace
  keywords survive, so the namespace name is ours)."
  (:require [common.elevated :refer [elevated]]
            [common.shortcut]
            [reagent.core :as r]
            [red.dom :as dom]
            [red.react :as react]
            [uni.core :refer [css cx]]))

;; The shown tooltip: props plus :id, :rect (anchor), :mouse-pos, :container-rect.
(defonce current (r/atom nil))
;; A tooltip waiting for its show delay: {:id :timer}.
(defonce ^:private pending (atom nil))
(defonce ^:private hide-timer (atom nil))
;; Once a tooltip has shown, neighbours show immediately for a while ("primed").
(defonce ^:private primed? (atom false))
(defonce ^:private prime-timer (atom nil))

(defn- clear-pending! [& {:keys [if-id]}]
  (when (or (nil? if-id) (= if-id (:id @pending)))
    (some-> @pending :timer js/clearTimeout)))

(defn- set-pending! [p] (clear-pending!) (reset! pending p))
(defn- clear-hide-timer! [] (some-> @hide-timer js/clearTimeout))

(defn- prime! []
  (reset! primed? true)
  (some-> @prime-timer js/clearTimeout)
  (reset! prime-timer (js/setTimeout #(reset! primed? false) 500)))

(defn- show! [{:keys [anchor-el- container-el-] :as props} anchor mouse-pos]
  (let [anchor (or (some-> anchor-el- deref) anchor)
        container-rect (some-> container-el- deref dom/bounding-rect (dom/inset-rect {:x 8 :y 8}))]
    (reset! current (assoc props :mouse-pos mouse-pos :rect (dom/bounding-rect anchor) :container-rect container-rect))))

(defn- unprime! []
  (reset! primed? false)
  (some-> @prime-timer js/clearTimeout))

;; A press anywhere outside the tooltip layer hides the shown tooltip and
;; cancels pending ones. Original: the window mousedown listener at
;; main.js:450647.
(defonce ^:private window-press-listener
  (js/window.addEventListener
   "mousedown"
   (fn [^js e]
     (when-let [cur @current]
       (when-not (or (:no-hide-on-window-click? cur)
                     (some-> (js/document.getElementById "tooltip-layer") (.contains (.-target e))))
         (reset! current nil)
         (clear-pending!)
         (clear-hide-timer!)
         (unprime!))))))

(defn- activate!
  "Shows the tooltip anchored at the event target's tooltip element."
  [{:keys [arrow-ref- data-tooltip-id id no-priming?] :as props} ^js e]
  (let [anchor (or (some-> arrow-ref- deref)
                   (dom/closest (.-target e) (str "[data-tooltip-id=\"" (or data-tooltip-id id) "\"]")))]
    (when anchor
      (when-not no-priming? (prime!))
      (show! props anchor (dom/event-pos e)))))

(defn- activate-after-delay! [{:keys [id delay] :as props} e]
  (clear-hide-timer!)
  (let [delay (if @primed? 0 delay)]
    (if (and (some? delay) (pos? delay))
      (let [target (.-target e) pos (dom/event-pos e)
            e' #js {:target target :clientX (:x pos) :clientY (:y pos)}]
        (set-pending! {:id id :timer (js/setTimeout #(activate! props e') delay)}))
      (activate! props e))))

(defn- hide-later! [{:keys [id hide-delay] :or {hide-delay 400}}]
  (clear-hide-timer!)
  (reset! hide-timer (js/setTimeout #(when (= id (:id @current)) (reset! current nil)) hide-delay)))

(defn- deactivate! [{:keys [id interactive-content? no-priming?] :as props} & {:keys [immediate?]}]
  (clear-pending! :if-id id)
  (when-not no-priming? (prime!))
  (when (= id (:id @current))
    (if (and interactive-content? (not immediate?))
      (hide-later! props)
      (reset! current nil))))

(defn hide!
  "Hides the shown tooltip. Original: jrd."
  []
  (when @current (deactivate! @current)))

(defn- split-hiccup
  "[tag attrs & children] with attrs defaulted to {}."
  [el]
  (let [[tag maybe-attrs & more] el]
    (with-meta (if (map? maybe-attrs) (into [tag maybe-attrs] more) (into [tag {}] (cons maybe-attrs more)))
      (meta el))))

(defn- chain-handlers
  "Adds `handlers` to `attrs`, calling any existing handler of the same name after ours."
  [attrs handlers]
  (reduce-kv (fn [attrs k ours] (let [theirs (get attrs k)] (assoc attrs k (fn [e] (ours e) (when theirs (theirs e))))))
             attrs handlers))

(defn- trigger
  [{:keys [touched- tooltip active? content data-tooltip-id id only-show-on-hover?] :as props} child]
  (let [[tag attrs & children] (split-hiccup child)
        pressed? (atom false)]
    (clear-pending! :if-id id)
    (when active?
      (if content (swap! current assoc :content content) (reset! current nil)))
    (let [attrs (cond-> attrs
                  (not data-tooltip-id) (assoc :data-tooltip-id id)
                  active? (assoc :aria-describedby (or data-tooltip-id id))
                  (and (not active?) (string? tooltip)) (assoc :aria-description tooltip))
          attrs (if content
                  (chain-handlers attrs
                                  {:on-mouse-enter (fn [e] (when-not @touched- (activate-after-delay! props e)))
                                   :on-focus (fn [e] (when (and (not @pressed?) (not only-show-on-hover?) (not (dom/pointer-down?)))
                                                       (activate! props e)))
                                   :on-blur (fn [_] (deactivate! props))
                                   :on-mouse-down (fn [_] (reset! pressed? true))
                                   :on-mouse-up (fn [_] (reset! pressed? false) (reset! touched- false))
                                   :on-mouse-leave (fn [_] (deactivate! props))
                                   :on-touch-start (fn [e] (activate-after-delay! props e) (reset! touched- true))
                                   :on-key-down (fn [e] (when (and (dom/escape-key? e) active?)
                                                          (deactivate! props :immediate? true)
                                                          (.stopPropagation e)))
                                   :on-touch-end (fn [_] (deactivate! props))})
                  attrs)]
      (into [tag attrs] children))))

(defn- tooltip* [props child]
  (r/with-let [id (str (gensym "G__"))
               touched- (atom false)
               active? (r/reaction (= id (:id @current)))]
    [trigger (assoc props :id id :touched- touched- :active? @active?) child]
    (finally
      (clear-pending! :if-id id)
      (when @active? (reset! current nil)))))

(defn- normalize
  "Builds the tooltip content (text plus keyboard shortcut) and defaults."
  [{:keys [tooltip shortcut delay disabled?] :as props}]
  (if (and (not disabled?) (or (not-empty tooltip) (not-empty shortcut)))
    (assoc props
           :content [elevated {}
                     (if (not-empty shortcut)
                       [:span {:class (css :display :inline-flex :align-items :center)}
                        tooltip [common.shortcut/shortcut shortcut :margin? (some? (not-empty tooltip))]]
                       [:span tooltip])]
           :arrow-size (get props :arrow-size 5)
           :class (cx (css :color (v :fg-base-elevated) :--shortcut-color "currentColor" :text-align :center
                           :white-space :nowrap :background-color (v :bg-menu-elevated)
                           :--shortcut-bg-color (v :bg-shortcut-elevated) :filter (v :shadow-filter-subtler-elevated)
                           :border-radius "2px" :padding-block "4px" :padding-inline "8px" :font-size "13px"
                           :font-weight 500 :line-height "18px" "us-92b29593")
                      (:class props))
           :delay (case delay :long 1000 (or delay 500)))
    props))

(defonce ^{:doc "An atom holding the element tooltips inside should point at instead of their
  trigger (nil for the trigger). Original: prd."}
  anchor-context
  (react/create-context "tooltip-anchor" nil))

(defn- tooltip-in-context [props child]
  (let [anchor-el- (react/use-context anchor-context)]
    (r/as-element [tooltip* (cond-> props anchor-el- (assoc :anchor-el- anchor-el-)) child])))

(defn tooltip [props child]
  [:f> tooltip-in-context (normalize props) child])

;; Rect edges. Original: fq, hq, cq, dq, iq, jq.
(defn- left [{:keys [x]}] x)
(defn- right [{:keys [x width]}] (+ x width))
(defn- center-x [{:keys [x width]}] (+ x (/ width 2)))
(defn- center-y [{:keys [y height]}] (+ y (/ height 2)))
(defn- top [{:keys [y]}] y)
(defn- bottom [{:keys [y height]}] (+ y height))

(defn- fit-axis [rect bounds pos size lo hi]
  (if (< (get bounds size) (get rect size))
    (if (<= (hi rect) (hi bounds)) (assoc rect pos (- (hi bounds) (get rect size))) (assoc rect pos (get bounds pos)))
    (update rect pos + (max 0 (- (lo bounds) (lo rect))) (min 0 (- (hi bounds) (hi rect))))))

(defn- fit-rect
  "Moves `rect` inside `bounds`. Original: CZa."
  [rect bounds]
  (-> rect (fit-axis bounds :x :width left right) (fit-axis bounds :y :height top bottom)))

(defn- popup-style
  "The popup's position for an alignment around the anchor rect. Original: Drd."
  [rect alignment distance side-offset align-to-mouse? mouse-pos offset]
  (let [{ox :x oy :y} (or offset {:x 0 :y 0})
        mouse? (and align-to-mouse? mouse-pos)
        round js/Math.round]
    (case alignment
      :left {:left (round (+ (- (left rect) distance) ox))
             :top (+ (if mouse? (:y mouse-pos) (round (center-y rect))) oy)
             :transform "translateX(-100%) translateY(-50%)"}
      :right {:left (round (+ (right rect) distance ox)) :top (round (+ (center-y rect) oy)) :transform "translateY(-50%)"}
      :right-top {:left (round (+ (right rect) distance ox)) :top (round (+ (top rect) oy))}
      :top {:left (+ (if mouse? (:x mouse-pos) (round (center-x rect))) ox)
            :top (round (+ (- (top rect) distance) oy))
            :transform "translateX(-50%) translateY(-100%)"}
      :bottom {:left (round (+ (center-x rect) ox)) :top (round (+ (bottom rect) distance oy)) :transform "translateX(-50%)"}
      :bottom-left {:left (round (+ (center-x rect) side-offset ox)) :top (round (+ (bottom rect) distance oy))
                    :transform "translateX(-100%)"}
      :top-left {:left (round (+ (center-x rect) side-offset ox)) :top (round (+ (- (top rect) distance) oy))
                 :transform "translateX(-100%) translateY(-100%)"}
      :top-align-left {:left (+ (left rect) ox) :top (round (+ (- (top rect) distance) oy)) :transform "translateY(-100%)"}
      :top-right {:left (round (+ (- (center-x rect) side-offset) ox)) :top (round (+ (- (top rect) distance) oy))
                  :transform "translateY(-100%)"}
      :bottom-right {:left (round (+ (- (center-x rect) side-offset) ox)) :top (round (+ (bottom rect) distance oy))}
      {})))

(defn arrow
  "The popup's pointer toward its anchor. Original: Grd."
  [arrow-size alignment & {:keys [side-offset]}]
  (let [size (+ 2 arrow-size)
        from-end (- side-offset size)
        turn (case alignment :left -90 (:right :right-top) 90 (:bottom :bottom-left :bottom-right) 180 0)]
    [:div {:aria-hidden true
           :class (css :position :absolute :background-color :inherit :width 0 :height 0 "us-dcf99de2 us-a898a0b0")
           :style (case alignment
                    :left {:top "50%" :left "100%"}
                    :right {:top "50%" :left 0}
                    :right-top {:top from-end :left 0}
                    :top {:top "100%" :left "50%"}
                    :top-left {:top "100%" :right from-end}
                    (:top-align-left :top-right) {:top "100%" :left side-offset}
                    :bottom {:top 0 :left "50%"}
                    :bottom-left {:top 0 :right from-end}
                    :bottom-right {:top 0 :left side-offset}
                    nil)}
     [:div {:class (css :background-color :inherit :border-bottom-right-radius "3px"
                        :clip-path "polygon(-20% 100%,100% -20%,100% 100%)")
            :style {:height size :width size
                    :transform (str "translate(-50%, -50%) rotate(45deg) rotate(" turn "deg)")}}]]))

(defn- popup
  "The shown tooltip: a box placed by its alignment, flipped or shifted to stay
  in the window, with an arrow. Original: Ird."
  [{tip :tooltip}]
  (let [{:keys [distance rect container-rect align-to-mouse? mouse-pos alignment interactive-content? style class
                arrow-size content]} tip
        el (react/use-ref nil)
        [measure? set-measure!] (react/use-state true)
        [offset set-offset!] (react/use-state nil)
        [alignment' set-alignment!] (react/use-state alignment)
        [side-offset set-side-offset!] (react/use-state 20)
        distance (if (map? distance) (get distance alignment') distance)]
    (react/use-layout-effect
     (fn []
       (if measure?
         (let [own (dom/bounding-rect (.-current el))
               width (or (:width (dom/bounding-rect (js/document.getElementById "root"))) (.-innerWidth js/window))
               margin 8
               min-offset (+ arrow-size 4)
               [new-alignment new-offset]
               (cond
                 (#{:bottom :top} alignment)
                 (cond (> (right own) (- width margin))
                       [(if (= alignment :bottom) :bottom-left :top-left) (max (- width margin (center-x rect)) min-offset)]
                       (< (left own) margin)
                       [(if (= alignment :bottom) :bottom-right :top-right) (max (- (center-x rect) margin) min-offset)])
                 (and (= alignment :left) (< (left own) margin)) [:right nil]
                 (and (= alignment :right) (> (right own) (- width margin))) [:left nil])]
           (when (and (some? new-alignment) (not= new-alignment alignment)) (set-alignment! new-alignment))
           (when (and (some? new-offset) (not= new-offset side-offset)) (set-side-offset! new-offset)))
         (when container-rect
           (let [own (dom/bounding-rect (.-current el))
                 fitted (fit-rect own container-rect)]
             (set-offset! {:x (- (:x fitted) (:x own)) :y (- (:y fitted) (:y own))}))))
       (set-measure! false)
       nil)
     #js [measure?])
    [:div (merge {:class (cx (css :color "#fff" :pointer-events :none :background-color "#000" :border-radius "3px"
                                  :align-items :center :width :max-content :padding "5px" :display :flex "us-6d04d89f")
                             (css :position :absolute)
                             (when interactive-content? (css :pointer-events :auto "us-bebef0c6"))
                             class)
                  :style (merge (popup-style rect alignment' distance side-offset align-to-mouse? mouse-pos offset) style)
                  :role :tooltip
                  :id (:id @current)
                  :ref #(when % (set! (.-current el) %))}
                 (when interactive-content?
                   {:on-mouse-enter clear-hide-timer!
                    :on-mouse-leave #(deactivate! tip)}))
     content
     (when arrow-size [arrow arrow-size alignment' :side-offset side-offset])]))

(defn tooltip-layer [{:keys [class style]}]
  [:div {:id "tooltip-layer"
         :class (cx (css :position :fixed :top 0 :left 0 :overflow :visible) class)
         :style style}
   (when-let [current @current]
     ^{:key (:id current)} [:f> popup {:tooltip current}])])
