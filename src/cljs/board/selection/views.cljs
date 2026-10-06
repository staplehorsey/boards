(ns board.selection.views
  "The selection layer of the canvas overlay: one selected object's chrome, or
  an outline around several, and the drag-selection rect. Original:
  board.selection.views (vLg, uLg, BMg, zMg, AMg; main.js:308437-308950) and
  EOf/OOf (main.js:238560-238600)."
  (:require [board.canvas.pointer.handle :as handle]
            [board.canvas.pointer.views]
            [board.connector.model :as connector]
            [board.connector.state :as connector-state]
            [board.connector.state.move-anchor :as move-anchor]
            [board.connector.state.move-edge :as move-edge]
            [board.group.object.views :as group-views]
            [board.guides.state.measure]
            [board.hover.views :as hover-views]
            [board.input.state]
            [board.movable.views.selection :as sel]
            [board.object.state.moving]
            [board.pointer.state.busy]
            [board.connector.views.quickadd :as dangling]
            [board.quickadd.state]
            [board.resize.state]
            [board.selection.state :as selection]
            [board.selection.views.multiselect :as multiselect]
            [board.state.access]
            [board.tool.state]
            [board.viewport.state]
            [board.wireframe.divider.endpoint :as divider-endpoint]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [red.platform :as platform]
            [red.hooks :as hooks]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(defn- locked? [object] (boolean (get-in object [:data :locked])))

(defn- editable-selection
  "Original: zMg."
  [object vk]
  (let [id (:item-id object)
        moving? (<sub :board.object.state.moving/moving-objects?)
        input? (<sub :board.input.state/is-input-object-id? id vk)
        ;; A text object being edited shows only its handles.
        text-input? (and (= :text (get-in object [:data :object-type])) input?
                         (not (<sub :board.resize.state/resizing-object?)))]
    ;; A component with handles of its own (a tooltip's tip) keeps its whole
    ;; chrome in a group.
    [(if (some? (sel/extra-handles object vk)) :g :<>)
     (when (and (not moving?) (not input?))
       ^{:key "extra-handles"} [sel/extra-handles object vk])
     (when (and (not moving?) (not text-input?))
       ^{:key "select-rect"} [sel/selection-outline object vk])
     (when (and (not moving?) (not input?) (not (<sub :board.guides.state.measure/measuring? vk)))
       ^{:key "object-handles"} [sel/object-handles object vk :no-edges? text-input?])
     ;; Nothing is added once the plan's object limit is used up (VB).
     (when (and (not (<sub :board.pointer.state.busy/pointer-busy?))
                (<sub :board.quickadd.state/over-zoom-threshold? vk)
                (not (<sub :workspace.state.get/object-limit-reached?)))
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
;; A selected wireframe line: the line in the selection color and a handle at
;; each end, which moves that end (board.wireframe.divider.endpoint); the
;; chrome is not drawn while an end is dragged.
;; Original: the :w-divider object-selection* (main.js:490930) with bVg.

(defn- endpoint-handle
  "The handle of one end of a selected line. Original: bVg with wNf."
  [vk object end zoom]
  (let [{:keys [x y]} (divider-endpoint/end-point object end)]
    [:g {:pointer-events :auto :class "us-0133cae6 us-71f2c6f5 us-830c48f3" :style {:transform (str "scale(" zoom ")")}}
     [:g {:class (str "us-9750bd04 " "us-61648c9c" " us-1b2cd455")
          :data-wc "divider-endpoint-handle"
          :on-mouse-down #(divider-endpoint/start-drag! vk object end %)
          :cursor "grab"}
      [:circle {:cx x :cy y :r 12}]]
     [:circle {:cx x :cy y :r 4 :stroke-width 1.5 :pointer-events :none
               :class "us-504e8cd5 us-361ddafe us-8b0761e5 us-41b3b48d us-a7477c9a us-9a4bade6 us-741e396d"}]]))

(defmethod object-selection* :w-divider [vk object]
  (let [zoom (<sub :board.viewport.state/zoom vk)
        locked? (or (get-in object [:data :locked]) (not (<sub :board.state.access/readwrite? vk)))
        gfx (get-in object [:data :gfx])
        [_ line] (when (vector? gfx) gfx)]
    ;; Nothing is drawn while an end is dragged.
    (when-not (<sub ::divider-endpoint/moving)
    [:g
     [:g {:on-mouse-down (when-not locked? #(multiselect/start-object-move! object vk %))}
      (when line
        [:line (assoc (second line) :fill :none :stroke "oklch(67% 0.184343 301)" :stroke-width 2
                      :stroke-linecap :round :stroke-linejoin :round :data-stroke nil)])]
     (when-not locked?
       [:<>
        [endpoint-handle vk object :from zoom]
        [endpoint-handle vk object :to zoom]])])))

;; ---------------------------------------------------------------------------
;; A selected connector: dashed lines from its ends' anchors to where it
;; leaves their objects, its path, and an anchor handle at each end.
;; Original: the :connector object-selection* (main.js:495956), ooh/noh/loh.
;; Dragging an end handle moves that end, dragging a waypoint moves it, and
;; dragging a handle between anchors adds a waypoint there; a double click
;; removes a waypoint (board.connector.state.move-anchor).
;; The label's outline drags the label along the line, or edits it on a
;; click (zLg).
;; A press on the line moves a connector with both ends free (BLg).
;; A locked connector, or one on a read-only board, has only the label's
;; outline and the line, which keep presses from reaching the board (qoh).

(defn- untrimmed
  "A dashed line along `u` (a unipath). Original: loh."
  [^js u zoom]
  (let [len (/ (.-length u) zoom)]
    (when (pos? len)
      (let [n (max 1 (js/Math.round (/ (+ len 5) 9)))
            dash (/ len (+ n (* 1.25 (- n 1))))]
        [:g.untrimmed
         [:path {:d (.toSVGPathData u) :fill :none :stroke "var(--us-selection-rect-875f4407)" :stroke-linecap :round
                 :stroke-linejoin :round :stroke-width 1.5 :vector-effect :non-scaling-stroke
                 :stroke-dasharray (str dash "," (* 1.25 dash)) :stroke-dashoffset 0}]]))))

(defn- untrimmed-ends
  "Dashed lines from each attached end's anchor to where the connector leaves
  its object. Original: ooh with noh."
  [object zoom]
  (let [{:keys [untrimmed-path cont-path from-id to-id]} (:data object)
        segs (some-> cont-path paper/segments-of)
        pt (fn [seg] (let [[x y] (if (number? (first seg)) seg (first seg))] {:x x :y y}))]
    (when (and untrimmed-path (seq segs))
      [:<>
       (when from-id [untrimmed (connector/untrimmed-part untrimmed-path (pt (first segs)) false) zoom])
       (when to-id [untrimmed (connector/untrimmed-part untrimmed-path (pt (last segs)) true) zoom])])))

(defn- label-drag-along!
  "The label drag: the label follows the pointer along the line; a click edits it."
  [vk object ^js e db]
  (let [id (:item-id object)
          page-pos (fn [^js e] (flow/sub @flow/app-db :board.viewport.state/window->board-pos vk
                                         {:x (.-pageX e) :y (.-pageY e)}))
          start (page-pos e)
          anchor (get-in object [:data :text-anchor])
          offset {:x (- (:x anchor) (:x start)) :y (- (:y anchor) (:y start))}]
      (handle/start! vk e
                     {:start [(fn [db] db)]
                      :move (fn [^js e] [connector-state/move-text-update vk id start offset (page-pos e)])
                      :finish [connector-state/move-text-finish id]
                      :cancel [(fn [db] (dissoc db :board.connector.state/moving-text?))]
                      :before-finish #(:board.connector.state/moving-text? @flow/app-db)
                      :after-finish (fn [moved?]
                                      (when-not moved?
                                        (flow/dispatch :board.input.state/set-input-object-id id vk :force? true)))})))

(defn- label-drag!
  "A press on a selected connector's label: dragging moves the label along
  the line; a click edits it. With shift held the connector joins the
  selection (toggling when it is in it), and a press on the label of one of
  several selected objects moves the selection instead. The pointer runner
  owns the drag, so Escape cancels it. Original: zLg's mouse handlers with
  cIh, and wLg."
  [vk object ^js e]
  (when (zero? (.-button e))
    (.stopPropagation e)
    (let [id (:item-id object)
          shift? (.-shiftKey e)
          db @flow/app-db]
      (when shift?
        ;; direct? is the cmd (ctrl) key: a plain shift press selects what a click on it would.
        (flow/dispatch-sync ::selection/select-object vk object :multiselect? true :direct? (boolean (if platform/mac? (.-metaKey e) (.-ctrlKey e)))))
      (if (or shift? (<= 2 (count (flow/sub @flow/app-db ::selection/selected-object-ids vk))))
        (multiselect/start-object-move! object vk e)
        (label-drag-along! vk object e db)))))

(defn- label-handle
  "The outline of a selected connector's label, which drags it; none on a
  locked connector. Original: zLg."
  [vk object zoom]
  (when-let [{:keys [x y width height]} (when-not (get-in object [:data :locked]) (get-in object [:data :text-rect]))]
    (let [g (* zoom 1.5 0.5)]
      [:rect {:x (- x 4 g) :y (- y 2 g) :width (+ width 8 (* 2 g)) :height (+ height 4 (* 2 g))
              :data-wc "connector-label-handle" :fill "rgba(0,0,0,0)" :stroke "var(--us-selection-rect-875f4407)"
              :stroke-width 1.5 :vector-effect :non-scaling-stroke :stroke-linecap :round :stroke-linejoin :round
              :on-mouse-down #(label-drag! vk object %)}])))

(defn- anchor-handle
  "A connector's anchor handle: an end, a waypoint (with a dot), or a smaller
  one between anchors that adds a waypoint when dragged. Original: wNf with
  KLg."
  [vk object {:keys [x y segment] :as anchor} zoom selected]
  (let [id (:item-id object)]
    [:g {:pointer-events :auto :class "us-0133cae6 us-71f2c6f5 us-830c48f3" :style {:transform (str "scale(" zoom ")")}}
     [:g {:class (str "us-9750bd04 " (if (and (some? segment) (= segment (:segment selected))) "us-89472e2e" "us-61648c9c") " us-1b2cd455")
          :data-wc "connector-anchor-handle"
          :on-mouse-down #(move-anchor/start-drag! vk id anchor %)
          :on-double-click #(move-anchor/remove-waypoint! vk id segment %)
          :cursor (if (<sub ::move-anchor/moving-anchor) "grabbing" "grab")}
      [:circle {:cx x :cy y :r 12}]]
     [:circle {:cx x :cy y :r 4 :stroke-width 1.5 :pointer-events :none
               :class (str "us-504e8cd5 us-361ddafe us-8b0761e5 us-41b3b48d"
                           (when (nil? segment) " us-a7477c9a us-9a4bade6 us-741e396d"))}]
     (when (number? segment)
       [:circle {:cx x :cy y :r 1.5 :pointer-events :none :class "us-814c52d8 us-2877d306"}])]))

(defn- edge-handle
  "A handle in the middle of one straight run of an elbow connector.
  Original: zNf.
  Dragging it moves the run (hoh). A double click lets a pinned run go, or
  swaps the anchor axis of the end it leaves from (WGg, with PBd/OBd)."
  [{:keys [x y]} horizontal? zoom & [on-mouse-down on-double-click]]
  (let [w (* zoom (if horizontal? 12 6))
        h (* zoom (if horizontal? 6 12))]
    [:g {:pointer-events :auto :class "us-6fe3ce62 us-bef2df86 us-a8913578 us-e4299483 us-e7fd34f5 us-d4c511e7"
         :data-wc "connector-edge-handle" :style {:cursor (if horizontal? "ns-resize" "ew-resize")}
         :on-mouse-down on-mouse-down :on-double-click on-double-click}
     [:circle {:cx x :cy y :r (* 12 zoom) :class "us-61648c9c us-1b2cd455"}]
     [:rect {:class "edge-handle" :x (- x (/ w 2)) :y (- y (/ h 2)) :width w :height h :rx zoom :ry zoom
             :stroke-width 1.5 :vector-effect :non-scaling-stroke :pointer-events :none}]]))

(defn- in-rect? [{:keys [x y width height]} {px :x py :y}]
  (and (<= x px (+ x width)) (<= y py (+ y height))))

(defn- nearest-in-rect
  "The point of `r` nearest `p`: `p` clamped into it, or, inside it, `p` moved
  to its nearest edge. Original: DZa."
  [{:keys [x y width height] :as r} {px :x py :y :as p}]
  (if (and (< x px (+ x width)) (< y py (+ y height)))
    (let [[side] (apply min-key second [[:top (- py y)] [:bottom (- (+ y height) py)]
                                        [:left (- px x)] [:right (- (+ x width) px)]])]
      (case side :top (assoc p :y y) :bottom (assoc p :y (+ y height)) :left (assoc p :x x) :right (assoc p :x (+ x width))))
    {:x (max x (min px (+ x width))) :y (max y (min py (+ y height)))}))

(defn- halfway [a b] {:x (+ (:x b) (* 0.5 (- (:x a) (:x b)))) :y (+ (:y b) (* 0.5 (- (:y a) (:y b))))})

(defn- edge-handle-spots
  "Where an elbow connector's run handles go: halfway along each run, or,
  when the label is in the way, beside the label toward the run's ends.
  [index pos horizontal?] each. Original: ioh."
  [object zoom]
  (let [{:keys [baseline-path edges text-rect]} (:data object)
        len (connector/path-length baseline-path)
        k (when text-rect (let [m (* 12 zoom)] {:x (- (:x text-rect) m) :y (- (:y text-rect) m)
                                                :width (+ (:width text-rect) (* 2 m)) :height (+ (:height text-rect) (* 2 m))}))
        indexed (map-indexed (fn [i e] (assoc e :index i)) edges)]
    (when (< 1 (count edges))
      (mapcat (fn [[q r]]
                (let [m (connector/point-at baseline-path (:offset q))
                      n (connector/point-at baseline-path (min (:offset r) len))
                      t (halfway m n)]
                  (for [p (if (and k (in-rect? k t))
                            (remove #(in-rect? k %) (map #(halfway % (nearest-in-rect text-rect %)) [m n]))
                            [t])]
                    [(:index r) p (some? (:y r))])))
              (partition 2 1 (cons {:offset 0} indexed))))))

(defn- edge-handles
  "A handle for each straight run of an elbow connector, when there are
  several. Original: joh."
  [vk object zoom]
  (let [spots (edge-handle-spots object zoom)]
    (into [:<>]
          (map-indexed (fn [j [i pos horizontal?]]
                         ^{:key j} [edge-handle pos horizontal? zoom
                                    #(move-edge/start-drag! vk (:item-id object) i %)
                                    (when (move-edge/run-toggleable? object i)
                                      (fn [^js e]
                                        (.stopPropagation e)
                                        (flow/dispatch ::move-edge/toggle-run vk (:item-id object) i)))])
                       spots))))

(defmethod object-selection* :connector [vk object]
  (let [{:keys [from-pos to-pos path connector-type]} (:data object)
        zoom (<sub :board.viewport.state/zoom vk)
        selected (<sub ::selection/selected-connector-anchor vk)
        d (when path (paper/path-data path 5))]
    (when (and path from-pos to-pos)
      [:<>
       [untrimmed-ends object zoom]
       ;; Original: rMg, last in the connector's chrome.
       ^{:key "dangling-quickadd"} [dangling/dangling-quickadd vk object]
       [:g {:on-double-click (fn [e]
                               ;; Original: uLg's double click, which edits the label.
                               (.stopPropagation e)
                               (flow/dispatch :board.input.state/set-input-object-id (:item-id object) vk :force? true))}
        [:path {:d d :fill :none :stroke-width 1.5 :stroke "oklch(67% 0.184343 301)"}]
        (if (or (get-in object [:data :locked]) (not (<sub :board.state.access/readwrite? vk)))
          ;; Original: qoh.
          [:g {:on-mouse-down #(.stopPropagation %)}
           [label-handle vk object zoom]
           [:path {:d d :fill :none :stroke-width (* 24 zoom) :stroke "rgba(0,0,0,0)"}]]
          [:g
           [label-handle vk object zoom]
           ;; A press on the line moves a connector with both ends free (BLg).
           [:path {:d d :fill :none :stroke-width (* 24 zoom) :stroke "rgba(0,0,0,0)"
                   :on-mouse-down (fn [^js e]
                                    (if (and (nil? (get-in object [:data :from-id])) (nil? (get-in object [:data :to-id])))
                                      (multiselect/start-object-move! object vk e)
                                      (.preventDefault e)))}]
           (if (= :elbow connector-type)
             [:<>
              [edge-handles vk object zoom]
              [anchor-handle vk object (assoc from-pos :segment :from) zoom selected]
              [anchor-handle vk object (assoc to-pos :segment :to) zoom selected]]
             (for [[i anchor] (map-indexed vector (connector/anchors object (* 12 zoom)))]
               ^{:key (str (if (some? (:segment anchor)) (:segment anchor) (str "mid-" i)))}
               [anchor-handle vk object anchor zoom selected]))])]])))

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
  "Outlines of several selected objects (those with a rect; while the
  filter menu hovers a kind, only those of it) and a rect around them.
  Original: EOf, with y0c and vx."
  [objects vk on-mouse-down]
  (when-not (<sub :board.object.state.moving/moving-objects?)
    (let [bounds (rect/bounding-rect (map #(get-in % [:data :rect]) objects))
          hover-ids (<sub ::selection/hover-selected-object-ids vk)]
      [:g
       (for [o objects
             :when (and (or (nil? hover-ids) (contains? hover-ids (:item-id o)))
                        (some? (get-in o [:data :rect])))]
         ^{:key (:item-id o)} [member-outline o])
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
  The original shows the object as the editor renders it while it is edited
  (mJ); the render copy here already follows the typing."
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

(flow/reg-sub ::any-selection-rect-active?
              ;; Original: B0c over the viewports.
              (fn [db] (boolean (some #(flow/sub db :board.selection.state/selection-rect-active? %)
                                      (flow/sub db :board.viewport.state/all-viewport-keys)))))
;; Dragging out a selection rect keeps the pointer busy.
(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::selection-rect [::any-selection-rect-active?])
