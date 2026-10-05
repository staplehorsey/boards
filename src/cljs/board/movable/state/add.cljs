(ns board.movable.state.add
  "New objects for the placement tools, and positioning the placeholder at
  the pointer. Original: board.movable.state.add (C1f, main.js:263615) and
  board.placeholder.state.pos (X1d, main.js:461355)."
  (:require [account.state.user]
            [board.grid.state :as grid]
            [board.guides.model :as guides]
            [board.object.state.default-style :as default-style]
            [board.object.state.transient :as transient]
            [board.placeholder.state :as placeholder]
            [board.tool.state :as tool]
            [board.viewport.state :as viewport]
            [items.state.select :as select]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def crosshair-cursor
  "Original: s_."
  "url('/s/images/cursor-crosshair_70cfe40f3b55d3f86ace156022a37b70.svg') 11 11, crosshair")

(defn- block
  "An empty paragraph. Original: the content made by Zxc (main.js:208889)."
  []
  {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content []}})

(defmulti new-object-data
  "The data of a new object for a placement tool."
  (fn [tool _db] (:type tool)))

(defmethod new-object-data :default [_ _] nil)

(defonce ^{:private true
           :doc "Template key -> the content of that tool's template. The original builds each
  tool's object once (the A3d/v2f templates) and places copies of it, so
  every object placed with a tool starts with the same block id."}
  template-content (atom {}))

(defn template-block
  "The content block of the template `k` (made once, by `make`)."
  ([k] (template-block k block))
  ([k make]
   (or (get @template-content k)
       (get (swap! template-content assoc k (make)) k))))

(defn- shape-content
  "One template block serves every shape type."
  [_shape-type]
  (template-block :shape))

(def ^:private shape-sizes
  "New shapes' sizes by type. Original: Tsf (with the shape tool info, v2f)."
  {:left-brace {:width 240 :height 168}
   :trapezoid {:width 240 :height 96}
   :triangle {:width 192 :height 144}
   :flipped-parallelogram {:width 240 :height 96}
   :cloud {:width 240 :height 168}
   :star {:width 240 :height 168}
   :parallelogram {:width 240 :height 96}
   :hexagon {:width 192 :height 168}
   :diamond {:width 192 :height 144}
   :cylinder {:width 192 :height 120}
   :ellipse {:width 144 :height 144}})

(defmethod new-object-data :shape [tool _]
  ;; The per-shape defaults (Tsf): sizes, a silver bracket, a triangle's text
  ;; at its bottom; with-default-style applies the saved style.
  {:object-type :shape
   :shape-type (or (:shape-type tool) :rect)
   :content (shape-content (or (:shape-type tool) :rect))
   :rect (get shape-sizes (:shape-type tool) {:width 192 :height 96})
   :style (cond-> {:color :white :deco :outline}
            (= :triangle (:shape-type tool)) (assoc :vertical-align :bottom)
            (= :left-brace (:shape-type tool)) (assoc :color :silver))
   :v 91
   :ideal-size (get shape-sizes (:shape-type tool) {:width 192 :height 96})
   :hitboxes nil
   :ref-item-deps nil})

(defmethod new-object-data :w-divider [_ _]
  ;; A line from the rect's top left (from-rel) to its other corner (to-rel).
  {:object-type :w-divider
   :style {:deco :outline :color :silver}
   :rect {:width 240 :height 0}
   :from-rel {:rx 0 :ry 0}
   :to-rel {:rx 1 :ry 1}
   :visible? false
   :v 91})

(defmethod new-object-data :text [_ _]
  {:object-type :text
   :autosize true
   :content (block)
   :rect {:width 0 :height 24}
   :style {:color :default :text-align :left}
   :v 91
   :hitboxes nil
   :ref-item-deps nil})

(defmethod new-object-data :frame [_ _]
  ;; Original: Lki with Fof (a plain section).
  {:object-type :frame
   :section true
   :frame-type :plain
   :clip-content false
   :style {:color :light-gray :deco :outline}
   :content (block)
   :rect {:width 1344 :height 756}
   :v 91})

(defmethod new-object-data :mindmap [_ _]
  ;; A mind map root. TODO(port): the saved default style and layouts.
  {:object-type :mindmap
   :autosize true
   :content (block)
   :hitboxes nil
   :inherited-style {:deco :outline :layout :horizontal :lines :curvy}
   :is-root? true
   :level 0
   :ref-item-deps nil
   :style nil
   :url nil
   :v 91
   :rect {:width 40 :height 72}})

(defn new-object
  "Original: Y1d/VU."
  [db tool board-id]
  (when-let [data (new-object-data tool db)]
    (default-style/with-default-style db {:item-id (random-uuid) :parent-id board-id :item-type :object :data data})))

(declare update-placeholder-pos)

(defn select-placement-tool
  "Makes `tool-key` the active tool, with a placeholder of its new object.
  Original: the tools' select events ($5, A3, zZg) with sN."
  [db tool-key & {:keys [visible?] :as opts}]
  (let [db (apply tool/select-pri-tool db tool-key (mapcat identity (dissoc opts :visible? :shortcut)))
        object (new-object db (tool/active-pri-tool db) (select/item-id db))]
    (let [db (placeholder/update-placeholder-object db object :visible? (boolean visible?))
          vk (when visible? (flow/sub db ::viewport/focused-pane-viewport-key))
          pos (when vk (flow/sub db ::viewport/pointer-pos vk))]
      ;; Shown straight away, it starts under the pointer (placeholder-pointer-pos).
      (if (and pos (number? (:x pos)))
        (update-placeholder-pos db vk pos true)
        db))))

(defmulti position-placeholder
  "The placeholder's rect with the pointer at board point `pos`. Original: X1d."
  (fn [object _pos] (get-in object [:data :object-type])))

(defmethod position-placeholder :default [object pos]
  (merge (get-in object [:data :rect]) pos))

(defmethod position-placeholder :text [object pos]
  (let [r (get-in object [:data :rect])]
    (merge r {:x (:x pos) :y (- (:y pos) (/ (:height r) 2))})))

(defn- snap-points [db {:keys [file-id] :as vk} exclude-id]
  (let [visible (flow/sub db ::viewport/visible-canvas-rect vk)]
    (for [[id o] (get-in db [::transient/objects file-id])
          :let [r (get-in o [:data :rect])]
          :when (and (not= id exclude-id) (not (:deleted o)) r
                     (or (nil? visible) (and (< (:x r) (+ (:x visible) (:width visible)))
                                             (< (:x visible) (+ (:x r) (:width r)))
                                             (< (:y r) (+ (:y visible) (:height visible)))
                                             (< (:y visible) (+ (:y r) (:height r))))))
          p (guides/object-snap-points r)]
      p)))

(defn snap-rect
  "Original: v4c (snap-rect-in-focused-pane)."
  [db vk r exclude-id]
  (let [zoom (flow/sub db ::viewport/zoom vk)
        grid-size (flow/sub db ::grid/grid-size vk)]
    (guides/snap-rect r (max (* guides/snap-distance zoom) (/ grid-size 2)) (snap-points db vk exclude-id) grid-size)))

(defn snap-point
  "Snaps a board point to snap lines, else to the grid. Original: M3c."
  [db vk p exclude-id]
  (let [r (snap-rect db vk (assoc p :width 0 :height 0) exclude-id)]
    (select-keys r [:x :y])))

(defn update-placeholder-pos
  "Moves the placeholder to board point `pos`; it shows while the pointer is
  over the canvas overlay. Original: C1f.
  TODO(port): no-snap (pN)."
  [db vk pos over-canvas?]
  (if-let [object (placeholder/placeholder-object db)]
    (let [r (snap-rect db vk (position-placeholder object pos) (:item-id object))]
      (placeholder/update-placeholder-object db (assoc-in object [:data :rect] r) :visible? over-canvas?))
    db))

(flow/reg-event ::update-placeholder-pos update-placeholder-pos)

;; A drawn shape remembers the size it was drawn at.
(defmethod placeholder/on-add-placeholder :shape [object _]
  (assoc-in object [:data :ideal-size] (select-keys (get-in object [:data :rect]) [:width :height])))
