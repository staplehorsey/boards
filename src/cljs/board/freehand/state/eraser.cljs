(ns board.freehand.state.eraser
  "The eraser: dragging it over strokes cuts away what it passes over, and
  deletes a stroke it takes entirely. The eraser's region is the stroke's
  half width plus 12 screen pixels around the pointer's path since the last
  move; a stroke is cut by subtracting the region from its path.
  Original: board.freehand.state.eraser (Pah, Lah, Qah, Rah, Sah, Tah and
  Vah; main.js:318159-318202, 498319-498337). The cutting is the path
  library's subtract, expandStroke and rectangle (geom/unipath.js)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.canvas.pointer.touch :as touch]
            [board.freehand.model :as model]
            [board.group.state :as group]
            [board.object.state.bounds :as bounds]
            [board.object.state.del :as del]
            [board.object.state.moving :as moving]
            [board.object.state.upd :as upd]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [items.state]
            [theme.state.token :as token]
            [uni.flow :as flow :refer [<sub]]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::touch-active? (fn [root] (:touch-active? root)) [::root])

(defn- ->core
  "A stroke's paper path as a path of the geometry library."
  [p]
  (unipath/fromPaperJSON (js/JSON.parse (paper/->json p))))

(defn- <-core [^js p]
  (paper/from-json (js/JSON.stringify (unipath/toPaperJSON p 5))))

(defn- touches-region?
  "Whether the stroke's path meets the eraser region: they cross, or a
  subpath starts inside the region. Original: qrb."
  [^js path ^js region]
  (boolean
   (or (.intersects path region)
       (and (.-closed region)
            (some (fn [^js sub] (when-let [^js s (.-firstSegment sub)] (.contains region (.-point s))))
                  (.subpaths path))))))

(defn- erased-object
  "Stroke `object` with the path `p` (of the geometry library): its drawing
  and rect follow. Original: ywb with the :freehand renderer."
  [object ^js p]
  (let [w (model/stroke-width (get-in object [:data :style]))
        b (.-bounds p)
        half (/ w 2)]
    (-> object
        (assoc-in [:data :path] (<-core p))
        (assoc-in [:data :gfx 1 :d] (.toSVGPathData p))
        ;; The rect is the stroke's bounds rounded outwards to whole units (the reference's, 347-eraser).
        (assoc-in [:data :rect] (let [x0 (js/Math.floor (- (.-x b) half)) y0 (js/Math.floor (- (.-y b) half))
                                      x1 (js/Math.ceil (+ (.-x b) (.-width b) half)) y1 (js/Math.ceil (+ (.-y b) (.-height b) half))]
                                  {:x x0 :y y0 :width (- x1 x0) :height (- y1 y0)})))))

(defn- cut-stroke
  "Cuts `region` out of stroke `object`, or deletes it when it is a point or
  nothing is left. Original: Lah."
  [db object ^js region]
  (let [^js path (->core (get-in object [:data :path]))]
    (if (and (<= (.-subpathCount path) 1) (<= (.-segmentCount path) 1))
      (-> (del/delete-object db object) (assoc-in [::root :any-hits?] true))
      (let [^js cut (.subtract path region #js {:trace false})]
        (if (identical? region cut)
          db
          (-> (if (.isEmpty cut)
                (del/delete-object db object)
                (upd/update-object db (erased-object object cut)))
              (assoc-in [::root :any-hits?] true)))))))

(defn- freehand? [object] (= :freehand (get-in object [:data :object-type])))

(defn erase
  "The eraser moved to board point `pos`: cuts the strokes between where it
  was and there. Original: Pah."
  [db {:keys [file-id] :as vk} pos touch?]
  (let [prev (or (get-in db [::root :prev-pos]) pos)
        zoom (flow/sub db ::viewport/zoom vk)
        pad (+ 12 (* 12 zoom))
        area (rect/outset {:x (min (:x pos) (:x prev)) :y (min (:y pos) (:y prev))
                           :width (js/Math.abs (- (:x pos) (:x prev))) :height (js/Math.abs (- (:y pos) (:y prev)))}
                          {:left pad :top pad :right pad :bottom pad})
        items (get-in db [:items file-id :woc :items])
        moving-ids (or (flow/sub db ::moving/all-moving-object-ids) #{})
        hits (for [id (flow/sub db ::bounds/objects-touching-rect file-id area)
                   :when (not (moving-ids id))
                   :let [object (get items id)]
                   :when (and object (not (:deleted object)) (freehand? object)
                              (if-let [c (group/object-clip-rect items object)] (rect/contains-point? c pos) true))
                   :let [r (+ (* 12 zoom) (/ (model/stroke-width (get-in object [:data :style])) 2))
                         region (if (= pos prev)
                                  (unipath/Unipath.rectangle
                                              #js {:x (- (:x pos) r) :y (- (:y pos) r) :width (* 2 r) :height (* 2 r)} r)
                                  (.expandStroke (unipath/Unipath.line (clj->js prev) (clj->js pos)) r #js {:cap "round"}))]
                   :when (touches-region? (->core (get-in object [:data :path])) region)]
               [object region])]
    (-> (reduce (fn [db [object region]] (cut-stroke db object region)) db hits)
        (update ::root assoc :touch-active? touch? :prev-pos pos))))

(flow/reg-event ::erase erase)

(defn- clean-up [db] (update db ::root dissoc :any-hits? :touch-active? :prev-pos))

(defn erase-finish
  "The pointer was released. Original: Rah."
  [db]
  (clean-up (undo/reg-checkpoint db)))

(defn erase-cancel
  "A second finger came down: what was erased is undone. Original: Sah."
  [db]
  (clean-up (if (get-in db [::root :any-hits?]) (undo/undo db) db)))

(flow/reg-event ::erase-finish erase-finish)
(flow/reg-event ::erase-cancel erase-cancel)

(defmethod tool-views/tool-mouse-down :freehand/eraser [_ vk ^js e]
  ;; Original: o6 :freehand/eraser. A checkpoint first, so the strokes cut
  ;; are one undo step.
  (when (zero? (.-button e))
    (let [touch? (touch/from-touch? e)
          listeners (atom nil)
          stop! (fn [] (doseq [[t h] @listeners] (.removeEventListener js/window t h)))]
      (reset! listeners
              {"pointermove" (fn [^js e] (flow/dispatch-sync ::erase vk (viewport/event-board-pos vk e :precise? true) touch?))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (stop!)
                             (flow/dispatch-sync ::erase-finish)))
               "touchstart" (fn [^js e]
                              (when (< 1 (.. e -touches -length))
                                (stop!)
                                (flow/dispatch-sync ::erase-cancel)))})
      (flow/dispatch-sync :board.undo.state/reg-checkpoint)
      (doseq [[t h] @listeners] (.addEventListener js/window t h))
      (flow/dispatch-sync ::erase vk (viewport/event-board-pos vk e :precise? true) touch?)
      (.stopPropagation e)
      nil)))

(defn eraser-circle
  "The eraser's size around a finger, shown while a touch erases. Original: Vah."
  [vk]
  (when (<sub ::touch-active?)
    (let [{:keys [x y]} (<sub ::viewport/pointer-pos vk)
          r (* 12 (<sub ::viewport/zoom vk))]
      [:ellipse {:cx x :cy y :rx r :ry r
                 :fill (token/theme-csscol (:file-id vk) :freehand-eraser-overlay)}])))
