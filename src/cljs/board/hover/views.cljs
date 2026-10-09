(ns board.hover.views
  "The outline of the object under the pointer. Original: board.hover.views
  (RMg, PMg, object-hover** OMg) with the highlight path (R5) and the
  object's outline path (ADc/yDc); main.js:206628-206641, 309005-309024,
  489997-490038.
  Comment badges light up in board.comment.box."
  (:require [board.connector.model :as connector-model]
            [board.hover.state :as hover]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [uni.core :refer [css]]
            [board.tool.state]
            [board.frame.state]
            [board.viewport.state]
            [board.placeholder.state]
            [board.object.state.transient]
            [board.object.state.moving]
            [board.selection.state]
            [board.group.state :as group]
            [board.group.object.state :as group-object]
            [items.state]
            [uni.flow :as flow :refer [<sub]]))

(defn outline-path
  "The object's outline as SVG path data. Original: ADc/yDc."
  [object]
  (let [{:keys [outline-path path rect]} (:data object)]
    (or (if (paper/path? outline-path) (paper/path-data outline-path 2) outline-path)
        (some-> path (paper/path-data 2))
        (when-let [{:keys [x y width height]} rect]
          (str "M" x "," y "h" width "v" height "h" (- width) "z")))))

(defn highlight
  "Original: R5 (not interactive)."
  [object d]
  [:path {:fill :none :data-wc "board-object-highlight" :class (css :stroke (v :object-hover-rect))
          :stroke-width 1.5 :vector-effect :non-scaling-stroke :stroke-linecap :round :stroke-linejoin :round
          :pointer-events :none :d d}])

(defmulti object-hover
  "The hover outline of `object`. Original: object-hover** (OMg)."
  (fn [_vk object] (get-in object [:data :object-type])))

(defmethod object-hover :default [vk object]
  (when (<sub ::hover/hover-outline-visible? vk (:item-id object))
    (when-let [d (outline-path object)]
      [highlight object d])))

(defn- object-hover* [vk object] (object-hover vk object))

(defn- mindmap-hover
  "A node is outlined only while the pointer is inside it (not by its
  collapse button), and not right after it is deselected until the
  pointer moves. Original: the :mindmap OMg."
  [_vk _object]
  (let [was-selected? (atom false) suppressed? (atom false) last-pos (atom nil)]
    (fn [vk object]
      (let [id (:item-id object)
            selected? (<sub :board.selection.state/selected-only-object-id? vk id)
            pos (<sub :board.viewport.state/pointer-pos vk)]
        (cond (and @was-selected? (not selected?)) (reset! suppressed? true)
              (not= @last-pos pos) (reset! suppressed? false))
        (reset! last-pos pos)
        (reset! was-selected? selected?)
        (when (and (<sub ::hover/hover-outline-visible? vk id) (not @suppressed?)
                   (some-> (get-in object [:data :rect]) (rect/contains-point? pos)))
          (when-let [d (outline-path object)]
            [highlight object d]))))))

(defmethod object-hover :mindmap [vk object] [mindmap-hover vk object])

(defmethod object-hover :connector [vk object]
  ;; The line, and its label's padded box when it has one. Original: the
  ;; :connector OMg with P6b.
  (when (<sub ::hover/hover-outline-visible? vk (:item-id object))
    (let [{:keys [path text-rect style]} (:data object)
          pad (if (and (not= :fill (:deco style)) (:bg-deco style)) [12 8] [4 2])
          label (when (and (rect/rect? text-rect) (pos? (:width text-rect)))
                  (let [[px py] pad {:keys [x y width height]} text-rect]
                    {:x (- x px) :y (- y py) :width (+ width (* 2 px)) :height (+ height (* 2 py))}))]
      [:<>
       (when (paper/path? path) [highlight object (paper/path-data path 2)])
       (when label
         (let [{:keys [x y width height]} label]
           [highlight object (str "M" x "," y "h" width "v" height "h" (- width) "z")]))])))

(defmethod object-hover :frame [vk object]
  ;; A 2px purple rect, along with its highlighted label. Original: the
  ;; :frame OMg with mch.
  (when (<sub :board.frame.state/frame-hover-outline-visible? vk (:item-id object))
    (let [{:keys [x y width height]} (get-in object [:data :rect])]
      [:rect {:x x :y y :width width :height height :fill :none :stroke "oklch(67% 0.184343 301)"
              :stroke-width (* 2 (<sub :board.viewport.state/zoom vk)) :stroke-linecap :round :stroke-linejoin :round}])))

(defn- connectable? [object]
  (and (hover/not-group? object) (not= :connector (get-in object [:data :object-type]))))

(defn- connect-highlight
  "While drawing a connector or moving one's end: the object it would
  attach to, or the block of it (a table's cell) the pointer is over (fEd).
  Original: IMg."
  [vk]
  (when-let [object (<sub ::hover/top-hover-object vk connectable?)]
    (let [pos (<sub :board.viewport.state/pointer-pos vk)
          shown (connector-model/block-object object (connector-model/block-id-at object pos))]
      (when-let [d (outline-path shown)]
        ^{:key (str (:item-id object))} [highlight object d]))))

(defmulti show-parent-highlight?
  "Whether an object that would take others in is highlighted as their
  parent. Original: board.group.model/show-parent-highlight? (KMg)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod show-parent-highlight? :default [object] (not (get-in object [:data :locked])))
(defmethod show-parent-highlight? :group [_] false)
(defmethod show-parent-highlight? :stack [_] false)

(defn- placeholder-parent-highlight
  "While placing an object: the object it would go into. Original: LMg."
  [vk]
  (when-let [pid (get-in (<sub :board.placeholder.state/placeholder-object) [:data :parent-object-id])]
    (when-let [parent (<sub :board.object.state.transient/object (:file-id vk) pid)]
      (when (show-parent-highlight? parent)
        (when-let [d (outline-path parent)]
          ^{:key (str pid)} [highlight parent d])))))

(defn- moving-parent-highlight
  "While moving objects: the objects they would go into, other than the
  parents they had (the original reparents them as they move and
  highlights the new parents, O4c's :highlight-parent-ids). A fast move
  (many objects) moves only sprites and reparents nothing as it goes, so it
  highlights nothing. Original: MMg.
  The objects that could take the moving ones don't move: their index is
  made once per move, not on every pointer move."
  [_vk]
  (let [last-key (volatile! nil)
        last-index (volatile! nil)
        index-of (fn [saved all-ids]
                   (if (and (identical? saved (first @last-key)) (= all-ids (second @last-key)))
                     @last-index
                     (let [index (group/candidate-index (apply dissoc saved all-ids))]
                       (vreset! last-key [saved all-ids])
                       (vreset! last-index index))))]
    (fn [vk]
      (let [{:keys [all-ids selected-ids file-id fast?]} (<sub :board.object.state.moving/fast-move)]
        (when-not fast?
          (let [pointer-pos (<sub :board.viewport.state/pointer-pos vk)
                objects (<sub :board.object.state.transient/board-objects file-id)
                saved (get-in @flow/app-db [:items file-id :woc :items])
                items (merge saved (select-keys objects all-ids))
                index (index-of saved all-ids)
                parents (into #{}
                              (keep (fn [id]
                                      (when-let [o (get items id)]
                                        (when-not (#{:mindmap :group} (get-in o [:data :object-type]))
                                          (let [p (group/calc-parent-id items o :direct-ids selected-ids :pointer-pos pointer-pos :index index)]
                                            (when (and p (not (contains? all-ids p))
                                                       (not= p (get-in o [:data :parent-object-id])))
                                              p))))))
                              all-ids)]
            (into [:<>]
                  (for [pid parents
                        :let [parent (get objects pid)]
                        :when (and parent (show-parent-highlight? parent))
                        :let [d (outline-path parent)]
                        :when d]
                    ^{:key (str pid)} [highlight parent d]))))))))

(defn- hover-target
  "What a hover over `object` outlines: the outermost group it is in below
  the entered group, as a click would select, else the object.
  Original: NMg."
  [vk object]
  (let [items (<sub :items.state/parent-children (:file-id vk))
        active (<sub :board.group.object.state/active-group-id vk)
        groups (take-while #(not= active %) (group-object/group-ids items object))]
    (or (some->> (last groups) (get items)) object)))

(defn hover-layer
  "Original: RMg (its default, PMg)."
  [vk]
  (cond
    (or (<sub :board.tool.state/active-connector?)
        (:connect-to-highlight? (<sub :board.tool.state/active-sec-tool)))
    [connect-highlight vk]

    (<sub :board.placeholder.state/placeholder-object)
    [placeholder-parent-highlight vk]

    (<sub :board.object.state.moving/moving-objects?)
    [moving-parent-highlight vk]

    :else
    (when-let [object (some->> (<sub ::hover/top-hover-object vk hover/not-group?) (hover-target vk))]
      ^{:key (str (:item-id object))} [object-hover* vk object])))
