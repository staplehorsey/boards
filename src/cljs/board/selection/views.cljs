(ns board.selection.views
  "The selection layer of the canvas overlay: one selected object's chrome, or
  an outline around several, and the drag-selection rect. Original:
  board.selection.views (vLg, uLg, BMg, zMg, AMg; main.js:308437-308950) and
  EOf/OOf (main.js:238560-238600)."
  (:require [board.connector.state.move-anchor :as move-anchor]
            [board.connector.state.move-edge :as move-edge]
            [board.group.object.views :as group-views]
            [board.guides.state.measure]
            [board.hover.views :as hover-views]
            [board.input.state]
            [board.movable.views.selection :as sel]
            [board.object.state.moving]
            [board.pointer.state.busy]
            [board.quickadd.state]
            [board.resize.state]
            [board.selection.state :as selection]
            [board.selection.views.multiselect :as multiselect]
            [board.state.access]
            [board.tool.state]
            [board.viewport.state]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [red.hooks :as hooks]
            [uni.core :refer [css cx]]
            [uni.flow :refer [<sub]]))

(defn- locked? [object] (boolean (get-in object [:data :locked])))

(defn- editable-selection
  "Original: zMg.
  TODO(port): the object limit (a workspace plan's, VB)."
  [object vk]
  (let [id (:item-id object)
        moving? (<sub :board.object.state.moving/moving-objects?)
        input? (<sub :board.input.state/is-input-object-id? id vk)
        ;; A text object being edited shows only its handles.
        text-input? (and (= :text (get-in object [:data :object-type])) input?
                         (not (<sub :board.resize.state/resizing-object?)))]
    [:<>
     (when (and (not moving?) (not text-input?))
       ^{:key "select-rect"} [sel/selection-outline object vk])
     (when (and (not moving?) (not input?) (not (<sub :board.guides.state.measure/measuring? vk)))
       ^{:key "object-handles"} [sel/object-handles object vk :no-edges? text-input?])
     (when (and (not (<sub :board.pointer.state.busy/pointer-busy?))
                (<sub :board.quickadd.state/over-zoom-threshold? vk))
       ^{:key "quickadd"} [sel/quickadd* object vk])]))

(defn- object-selection
  "Original: BMg."
  [object vk]
  (if (and (<sub :board.state.access/readwrite? vk) (not (locked? object)))
    [editable-selection object vk]
    [sel/selection-outline object vk]))

(defmulti object-selection*
  "The chrome of a single selected object. Original: uLg."
  (fn [_vk object] (get-in object [:data :object-type])))

(defmethod object-selection* :default [vk object] [object-selection object vk])

;; ---------------------------------------------------------------------------
;; A selected connector: dashed lines from its ends' anchors to where it
;; leaves their objects, its path, and an anchor handle at each end.
;; Original: the :connector object-selection* (main.js:495956), ooh/noh/loh.
;; Dragging an end handle moves that end (board.connector.state.move-anchor).
;; TODO(port): dragging waypoints and segments (xbn), the label's text
;; selection, locked and read-only connectors (qoh).

(defn- untrimmed
  "A dashed line from `a` to `b` ({:x :y}). Original: loh."
  [a b zoom]
  (let [len (/ (js/Math.hypot (- (:x b) (:x a)) (- (:y b) (:y a))) zoom)]
    (when (pos? len)
      (let [n (max 1 (js/Math.round (/ (+ len 5) 9)))
            dash (/ len (+ n (* 1.25 (- n 1))))]
        [:g.untrimmed
         [:path {:d (paper/path-data (paper/path [[(:x a) (:y a)] [(:x b) (:y b)]] false) 5)
                 :fill :none :stroke-dasharray (str dash "," (* 1.25 dash)) :stroke-width 1.5
                 :stroke "var(--us-selection-rect-875f4407)"}]]))))

(defn- anchor-handle
  "Original: the connector's anchor handle (rMg, wNf)."
  [{:keys [x y]} & [on-mouse-down active?]]
  [:g {:pointer-events :auto :class "us-0133cae6 us-71f2c6f5 us-830c48f3" :style {:transform "scale(1)"}}
   [:g {:class (str "us-9750bd04 " (if active? "us-89472e2e" "us-61648c9c") " us-1b2cd455")
        :data-wc "connector-anchor-handle" :on-mouse-down on-mouse-down}
    [:circle {:cx x :cy y :r 12}]]
   [:circle {:class "us-504e8cd5 us-361ddafe us-8b0761e5 us-41b3b48d" :cx x :cy y :r 4 :stroke-width 1.5
             :pointer-events :none}]])

(defn- edge-handle
  "A handle in the middle of one straight run of an elbow connector.
  Original: zNf.
  TODO(port): dragging it moves the run (hoh), double-click pins it (WGg)."
  [{:keys [x y]} horizontal? zoom & [on-mouse-down]]
  (let [w (* zoom (if horizontal? 12 6))
        h (* zoom (if horizontal? 6 12))]
    [:g {:pointer-events :auto :class "us-6fe3ce62 us-bef2df86 us-a8913578 us-e4299483 us-e7fd34f5 us-d4c511e7"
         :data-wc "connector-edge-handle" :style {:cursor (if horizontal? "ns-resize" "ew-resize")}
         :on-mouse-down on-mouse-down}
     [:circle {:cx x :cy y :r (* 12 zoom) :class "us-61648c9c us-1b2cd455"}]
     [:rect {:class "edge-handle" :x (- x (/ w 2)) :y (- y (/ h 2)) :width w :height h :rx zoom :ry zoom
             :stroke-width 1.5 :vector-effect :non-scaling-stroke :pointer-events :none}]]))

(defn- edge-handles
  "One handle per straight run of the baseline, when there are several.
  Original: the edge handles of joh (main.js:323760-323830).
  TODO(port): runs under the label get two handles, beside it."
  [vk object zoom]
  (let [pts (some->> (get-in object [:data :baseline-path]) paper/segments-of
                     (map (fn [seg] (let [[x y] (if (number? (first seg)) seg (first seg))] {:x x :y y}))))
        runs (partition 2 1 pts)]
    (when (< 1 (count runs))
      (into [:<>]
            (map-indexed (fn [i [a b]]
                           ^{:key i} [edge-handle {:x (/ (+ (:x a) (:x b)) 2) :y (/ (+ (:y a) (:y b)) 2)}
                                      (= (:y a) (:y b)) zoom
                                      ;; Only the middle of three runs moves yet.
                                      (when (and (= 3 (count runs)) (= 1 i))
                                        #(move-edge/start-drag! vk (:item-id object) i %))])
                         runs)))))

(defmethod object-selection* :connector [vk object]
  (let [{:keys [from-pos to-pos path]} (:data object)
        segs (some-> path paper/segments-of)
        pt (fn [seg] (let [[x y] (if (number? (first seg)) seg (first seg))] {:x x :y y}))
        start (some-> (first segs) pt)
        end (some-> (last segs) pt)
        zoom (<sub :board.viewport.state/zoom vk)
        anchor (<sub ::selection/selected-connector-anchor vk)
        d (when path (paper/path-data path 5))]
    (when (and start end from-pos to-pos)
      [:<>
       [untrimmed from-pos start zoom]
       [untrimmed to-pos end zoom]
       [:g
        [:path {:d d :fill :none :stroke-width 1.5 :stroke "oklch(67% 0.184343 301)"}]
        [:g
         [:path {:d d :fill :none :stroke-width 24 :stroke "rgba(0,0,0,0)"}]
         (when (= :elbow (get-in object [:data :connector-type])) [edge-handles vk object zoom])
         [anchor-handle from-pos #(move-anchor/start-drag! vk (:item-id object) :from %) (= :from (:segment anchor))]
         [anchor-handle to-pos #(move-anchor/start-drag! vk (:item-id object) :to %) (= :to (:segment anchor))]]]])))

(defn- member-outline
  "The outline of one of several selected objects. Original: BOf."
  [object]
  [:path {:d (hover-views/outline-path object)
          :fill :none
          :class (css :stroke (v :selection-rect))
          :stroke-width 1.5
          :stroke-linecap :round
          :stroke-linejoin :round
          :vector-effect :non-scaling-stroke
          :pointer-events :none}])

(defn multi-selection
  "Outlines of several selected objects and a rect around them. Original: EOf.
  TODO(port): outlines only for hover-selected ids (y0c), visibility (vx)."
  [objects vk on-mouse-down]
  (when-not (<sub :board.object.state.moving/moving-objects?)
    (let [bounds (rect/bounding-rect (map #(get-in % [:data :rect]) objects))]
      [:g
       (for [o objects] ^{:key (:item-id o)} [member-outline o])
       (when bounds
         [:<>
          ^{:key "outline"}
          [:rect (assoc bounds
                        :data-wc "board-multiselection"
                        :fill-opacity 0
                        :class (css :stroke (v :selection-rect))
                        :stroke-width 1.5
                        :vector-effect :non-scaling-stroke
                        :stroke-linecap :round
                        :stroke-linejoin :round
                        :pointer-events :auto
                        :on-mouse-down on-mouse-down)]
          (when (and (<sub :board.state.access/readwrite? vk)
                     (not (<sub ::selection/selection-rect-active? vk))
                     (not-any? locked? objects))
            ^{:key "handles"}
            [sel/handles {:objects objects :viewport-key vk :sel-rect bounds
                          :width? (pos? (:width bounds)) :height? (pos? (:height bounds))}])])])))

(defn- drag-rect
  "The drag-selection rect. Original: OOf."
  [vk]
  (when-let [r (<sub ::selection/selection-rect vk)]
    [:rect (assoc r
                  :data-wc "board-selection-rect"
                  :class (cx (css :stroke (v :selection-mouse-rect-border)) (css :fill (v :selection-mouse-rect-bg)))
                  :stroke-width 0.5
                  :vector-effect :non-scaling-stroke
                  :on-mouse-down (fn [e] (multiselect/start-move! vk e)))]))

(defn selection-layer
  "Original: vLg.
  TODO(port): the input object's rendered version while editing."
  [vk]
  (let [objects (<sub ::selection/selected-objects vk)
        n (count objects)]
    [:<>
     ^{:key "active-group-selection"} [group-views/active-group-rect vk]
     (cond
       (or (>= n 2) (<sub ::selection/selection-rect-active? vk))
       [multi-selection objects vk (fn [e] (multiselect/start-move! vk e))]

       (= 1 n)
       (let [object (first objects)]
         ^{:key (:item-id object)} [object-selection* vk object]))
     ^{:key "mouse-selection-bg"} [drag-rect vk]]))

;; Picking a tool clears the selection. Original: the
;; :board.selection.state/on-will-set-tool hook (main.js:445505); registered
;; here because board.selection.state can't require board.tool.state (cycle).
(hooks/add-hook :board.tool.state/on-will-set-tool :board.selection.state/on-will-set-tool
                (fn [db vk tool] (if (and tool vk) (selection/unselect-objects db vk) db)))
