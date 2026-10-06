(ns board.contextbar.state.frame
  "Where the context bar sits: the selection's rect (plus rects it must not
  cover) and the bar's measured width, turned into a screen position above
  (or, without room, below) the selection. Original: main.js:461297-461355."
  (:require [board.compound.selection]
            [board.connector.model.dangling :as dangling]
            [board.object.state.moving]
            [board.object.state.transient]
            [board.quickadd.state]
            [board.selection.state]
            [board.state.access]
            [board.toolbar.mode.state]
            [board.viewport.state]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)

(defn update-root [db f & args] (apply update db ::root f args))

(flow/reg-event ::update-root update-root)

(defn full-rect
  "The object's rect grown to its text rect. Original: $W.wJ (default method)."
  [object]
  (let [r (get-in object [:data :rect])]
    (when r (or (rect/bounding-rect [r (get-in object [:data :text-rect])]) r))))

(defmulti contextbar-alignment-rect
  "The rect of an object the bar aligns to. Original: F1d (default: I1d)."
  (fn [object _] (get-in object [:data :object-type])))

(defmethod contextbar-alignment-rect :default [object {:keys [quickadd-visible? zoom]}]
  (let [r (full-rect object)]
    (if (and r quickadd-visible?)
      (rect/outset r {:left 0 :top (* 20 zoom) :right 0 :bottom (* 20 zoom)})
      r)))

(defmethod contextbar-alignment-rect :connector [object {:keys [zoom only-selected? dangling-button?]}]
  ;; The line, when it is the only thing selected its whole length, anchors
  ;; included (the untrimmed path's bounds), and the quick-add button at a
  ;; loose end. Original: the :connector F1d.
  (let [r (get-in object [:data :rect])
        segs (when only-selected? (some-> (get-in object [:data :untrimmed-path]) paper/segments-of))
        pts (map (fn [seg] (if (number? (first seg)) seg (first seg))) segs)
        u (when (seq pts)
            (let [xs (map first pts) ys (map second pts)]
              {:x (apply min xs) :y (apply min ys)
               :width (- (apply max xs) (apply min xs)) :height (- (apply max ys) (apply min ys))}))
        button (when (and dangling-button? (get-in object [:data :cont-path]))
                 (when-let [[end] (dangling/dangling-end object)]
                   (let [[tip q] (dangling/tip object end)
                         c (dangling/button-center tip q zoom)
                         s (* zoom 21)]
                     {:x (- (:x c) (/ s 2)) :y (- (:y c) (/ s 2)) :width s :height s})))]
    (rect/bounding-rect (remove nil? [r button u]))))

(defmulti supports-connector-quickadd?
  "Original: v1d (board.object.model)."
  (fn [object] (get-in object [:data :object-type])))

(defmethod supports-connector-quickadd? :default [_] false)
(defmethod supports-connector-quickadd? :shape [_] true)
(defmethod supports-connector-quickadd? :icon [_] true)

(defmulti quickadd-visible?
  "Whether the object shows quick-add arrows, which the bar keeps clear of.
  Original: the :quickadd-visible? of contextbar-alignment-rect-deps (YUm);
  by default :board.quickadd.state/show-connector-quickadd? (w1d)."
  (fn [object _mode] (get-in object [:data :object-type])))

(defmethod quickadd-visible? :default [object mode]
  (and (supports-connector-quickadd? object) (= :flowchart mode)))

(defmulti contextbar-collision-rects
  "Rects of an object the bar must not cover (e.g. a frame's label).
  Original: kGg."
  (fn [object] (get-in object [:data :object-type])))

(defmethod contextbar-collision-rects :default [_] nil)

(flow/reg-sub ::get-contextbar-alignment-rect
              (fn [{:keys [zoom mode only-selected? writable? zoomed-in? moving? attached selected-sub-object]} object _vk]
                (contextbar-alignment-rect
                 object {:zoom zoom :quickadd-visible? (quickadd-visible? object mode)
                         :only-selected? only-selected?
                         ;; The selected participant or event of a sequence diagram.
                         :selected-sub-object selected-sub-object
                         ;; Whether the loose end's button shows. Original: qMg.
                         :dangling-button? (boolean (and writable? zoomed-in? only-selected? (not moving?)
                                                         (= :flowchart mode) attached
                                                         (supports-connector-quickadd? attached)))}))
              (fn [object vk] {:zoom [:board.viewport.state/zoom vk]
                               :mode [:board.toolbar.mode.state/toolbar-mode-for vk]
                               :only-selected? [:board.selection.state/selected-only-object-id? vk (:item-id object)]
                               :selected-sub-object [:board.compound.selection/selected-sub-object (:item-id object)]
                               :writable? [:board.state.access/readwrite? vk]
                               :zoomed-in? [:board.quickadd.state/over-zoom-threshold? vk]
                               :moving? [:board.object.state.moving/moving-objects?]
                               :attached [:board.object.state.transient/object (:file-id vk)
                                          (some-> (dangling/dangling-end object) second)]}))

(flow/reg-sub ::rect (fn [root & _] (:rect root)) [::root])
(flow/reg-sub ::collision-rects (fn [root & _] (:collision-rects root)) [::root])
(flow/reg-sub ::width (fn [root & _] (:width root)) [::root])

(defn set-rects
  "Original: L1d."
  [db rects]
  (update-root db merge rects))

(flow/reg-event ::set-rects set-rects)

(defn set-width
  "The measured bar content width, plus padding, rounded up to even.
  Original: P1d."
  [db w]
  (let [w (js/Math.floor (+ w 11))]
    (update-root db assoc :width (+ w (mod w 2)))))

(flow/reg-event ::set-width set-width)

(defn- overlaps?
  "Strict overlap. Original: uZa."
  [a b]
  (not (or (>= (rect/left a) (rect/right b)) (<= (rect/right a) (rect/left b))
           (>= (rect/top a) (rect/bottom b)) (<= (rect/bottom a) (rect/top b)))))

(flow/reg-sub ::contextbar-object-rect
              ;; The object rect grown by the collision rects under the bar's band.
              ;; Original: R1d.
              (fn [{:keys [width zoom object-rect collision-rects]} _]
                (when object-rect
                  (let [w (* (or width 0) zoom)
                        band {:x (- (:x (rect/center object-rect)) (* 0.5 w)) :y (- (:y object-rect) (* 60 zoom))
                              :width w :height (* 40 zoom)}]
                    (rect/bounding-rect (into [object-rect] (filter #(overlaps? band %)) (apply concat collision-rects))))))
              (fn [vk] {:object-rect [::rect] :collision-rects [::collision-rects] :width [::width]
                        :zoom [:board.viewport.state/zoom vk]}))

(flow/reg-sub ::contextbar-pos
              ;; Above the object when there's room, else below it, kept on screen.
              ;; Original: U1d.
              (fn [{:keys [contextbar-object-rect width offset zoom vp-size]} _]
                (when contextbar-object-rect
                  (let [r contextbar-object-rect
                        below (/ (- (rect/bottom r) (:y offset)) zoom)
                        above (- (/ (- (:y r) (:y offset)) zoom) 40 20)
                        below' (+ below 20)
                        max-y (- (:height vp-size) 40 76)
                        y (if (and (< above 20) (>= (min below' max-y) below)) below' above)
                        x (/ (- (:x (rect/center r)) (:x offset)) zoom)
                        min-x (+ 84 (/ width 2))
                        max-x (- (:width vp-size) (if (number? width) (/ width 2) 0) 20)]
                    {:x (js/Math.round (max (min x max-x) min-x))
                     :y (js/Math.round (min (max y 20) max-y))})))
              (fn [vk] {:contextbar-object-rect [::contextbar-object-rect vk] :width [::width]
                        :offset [:board.viewport.state/stage-offset vk] :zoom [:board.viewport.state/zoom vk]
                        :vp-size [:board.viewport.state/viewport-rect vk]}))

(flow/reg-sub ::min-x-satisfied?
              (fn [{:keys [contextbar-pos width]} _] (>= (:x contextbar-pos) (+ 84 (/ width 2))))
              (fn [vk] {:contextbar-pos [::contextbar-pos vk] :width [::width]}))
