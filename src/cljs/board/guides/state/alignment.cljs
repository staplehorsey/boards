(ns board.guides.state.alignment
  "Snap points of the objects around a move, placement or resize, and the
  alignment guides they show. Original: board.guides.state.alignment (j3c,
  B3c, D3c; main.js:214901-215020, 446648-446664)."
  (:require [board.object.model :refer [frame?]]
            [board.group.object.state :as group-object]
            [board.group.state]
            [board.guides.model :as model]
            [board.guides.state.toggle]
            [board.hover.state]
            [board.object.state.moving :as moving]
            [board.placeholder.state :as placeholder]
            [board.resize.state.info :as resize-info]
            [board.selection.state :as selection]
            [board.tool.state]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [items.state]
            [uni.flow :as flow]))

(defn- with-descendants
  "`ids` and the ids of the live objects nested in them."
  [items ids]
  (let [by-parent (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals items)))]
    (loop [todo (vec ids) seen (set ids)]
      (if-let [id (peek todo)]
        (let [kids (remove (comp seen :item-id) (get by-parent id))]
          (recur (into (pop todo) (map :item-id kids)) (into seen (map :item-id kids))))
        seen))))

(defn- in-frame?
  "Whether `object` lies in a frame. Original: I2c (object-frame)."
  [items object]
  (->> (iterate #(get items (get-in % [:data :parent-object-id])) object)
       rest
       (take-while some?)
       (some frame?)
       boolean))

(defn- selected-ids
  "Original: e3c, a resize snaps the selected objects' own edges; a move
  leaves out their children too."
  [items ids resizing?]
  (if resizing? ids (with-descendants items ids)))

(flow/reg-sub ::selected-object-ids
              (fn [{:keys [items ids]} _vk resizing?] (selected-ids items ids resizing?))
              (fn [{:keys [file-id] :as vk} _]
                {:items [:items.state/parent-children file-id]
                 :ids [:board.selection.state/selected-object-ids vk]}))

(defn- connector-edge-points
  "A connector's runs as snap points. Original: X6b."
  [object]
  (let [r (get-in object [:data :rect])]
    (keep (fn [e] (cond (:x e) {:x (js/Math.floor (:x e)) :rect r}
                        (:y e) {:y (js/Math.floor (:y e)) :rect r}))
          (get-in object [:data :edges]))))

(defn- snap-points
  "The snap points of `items` (the board's saved objects) in `visible` (in
  `hover-frame`, when there is one), leaving out `selected`, `moving-ids`
  and the active group. See active-snap-points."
  [items {:keys [selected moving-ids active-group visible hover-frame hidden]}
   {:keys [extra-snap-points only-object-id connector-edges?]}]
  (let [area (if-let [fr (get-in hover-frame [:data :rect])]
               (let [l (max (rect/left visible) (rect/left fr)) t (max (rect/top visible) (rect/top fr))]
                 {:x l :y t :width (- (min (rect/right visible) (rect/right fr)) l)
                  :height (- (min (rect/bottom visible) (rect/bottom fr)) t)})
               visible)
        frame-selected? (some #(frame? (get items %)) selected)
        moving-ids (or moving-ids #{})]
    (into (vec extra-snap-points)
          (comp (filter (fn [[id o]]
                          (and (not (:deleted o))
                               (or (nil? only-object-id) (= only-object-id id))
                               (not (contains? selected id))
                               (not (contains? moving-ids id))
                               (not= active-group id)
                               ;; Objects the canvas hides (a stack's cards while its panel lists them) are not there to align to.
                               (not (and (get-in o [:data :parent-object-id]) (board.group.state/hidden-object-in? hidden o)))
                               (or (not frame-selected?) (frame? o) (not (in-frame? items o))))))
                (mapcat (fn [[_ o]]
                          (let [r (get-in o [:data :rect])]
                            (when (and (rect/rect? r) (rect/rect? area) (rect/intersects? r area))
                              (concat (model/object-snap-points o)
                                      (when connector-edges? (connector-edge-points o))))))))
          items)))

(defn- snap-inputs
  "What the snap points depend on, as subscriptions."
  [{:keys [file-id] :as vk} resizing?]
  {:selected [::selected-object-ids vk resizing?]
   :moving-ids [::moving/all-moving-object-ids]
   :active-group [:board.group.object.state/active-group-id vk]
   :visible [::viewport/visible-canvas-rect vk]
   :hover-frame [:board.hover.state/top-hover-object vk frame?]
   :hidden [:board.group.state/board-hidden-children file-id]})

(defn active-snap-points
  "The snap points of the objects in view (in the frame under the pointer,
  when there is one), leaving out the selected, moving and active group's
  objects. Original: j3c (with l3c's inputs); nil while guides are hidden.
  The objects are the board's saved objects (l3c's GA, parent-children),
  not the render copies a move draws, so a move doesn't change them.
  `resizing?` keeps the selected objects' children; `connector-edges?`
  (while a connector's anchor or run moves) adds the runs of connectors
  (X6b); `only-object-id` keeps only that object's points."
  [db {:keys [file-id] :as vk} & {:keys [resizing?] :as opts}]
  (when-not (flow/sub db :board.guides.state.toggle/hide-guides?)
    (snap-points (flow/sub db :items.state/parent-children file-id)
                 (update-vals (snap-inputs vk resizing?) #(apply flow/sub db %))
                 opts)))

(flow/reg-sub ::active-snap-points
              ;; The inputs are subscriptions, so the points are worked out again only when one
              ;; of them changes: not as objects move (the move snaps to these, through
              ;; flow/sub-cached, as the original's u4c reads j3c with M2a).
              (fn [{:keys [hide? items inputs]} _vk]
                (when-not hide? (snap-points items inputs nil)))
              (fn [{:keys [file-id] :as vk}]
                {:hide? [:board.guides.state.toggle/hide-guides?]
                 :items [:items.state/parent-children file-id]
                 :inputs (snap-inputs vk [::resize-info/resizing? vk])}))
(flow/reg-sub ::active-resize-snap-points (fn [db vk] (active-snap-points db vk :resizing? true)))
(flow/reg-sub ::focused-pane-active-snap-points
              (fn [db] (some->> (flow/sub db ::viewport/focused-pane-viewport-key) (active-snap-points db))))

(flow/reg-sub ::all-guides
              ;; Original: B3c.
              ;; A moving connector anchor's (z3c) and elbow run's guides come first.
              ;; The snap points come from their own (held) subscription.
              (fn [{:keys [db points]} vk]
                (let [
                      ;; (Read by key: those namespaces require this one.)
                      anchor (get db (keyword "board.connector.state.move-anchor" "moving"))
                      run (get db (keyword "board.connector.state.move-edge" "moving"))
                      divider-point (:point (get db (keyword "board.wireframe.divider.endpoint" "moving")))
                      moving-connector (fn [m] (when (:moved? m) (get-in db [:items (:file-id vk) :woc :items (:id m)])))
                      anchor-point (when-let [c (moving-connector anchor)]
                                     (let [d (:data c) seg (:segment anchor)]
                                       (cond (= :from seg) (:from-pos d)
                                             (= :to seg) (:to-pos d)
                                             (number? seg) (get (:points d) seg))))
                      run-edge (when (moving-connector run) (:edge run))
                      ;; The connector tool over an object: where a connector would start.
                      preadd (when (= :connector (:type (flow/sub db :board.tool.state/active-pri-tool)))
                               (get db (keyword "board.connector.state.add" "preadd")))
                      object (flow/sub db ::placeholder/visible-placeholder-object-in vk)
                      bounds (flow/sub db ::moving/moving-objects-bounds)
                      edges (flow/sub db ::resize-info/resize-edges vk)]
                  (cond
                    preadd (model/point-guides (:points preadd) (assoc (:pos preadd) :universal? true))

                    anchor-point (model/point-guides points (assoc (select-keys anchor-point [:x :y]) :universal? true))
                    divider-point (model/point-guides points (assoc (select-keys divider-point [:x :y]) :universal? true))
                    run-edge (model/point-guides points (assoc (select-keys run-edge [:x :y]) :universal? true))

                    edges (model/point-guides points (assoc edges :universal? true))

                    (and (flow/sub db :board.tool.state/active-pri-tool) object)
                    (model/rect-guides points (model/snapping-rect object))

                    (and bounds (some model/show-guides? (flow/sub db ::selection/selected-objects vk)))
                    (model/rect-guides points bounds))))
              (fn [vk] {:db [:uni.flow/app-db] :points [::active-snap-points vk]}))

(flow/reg-sub ::guides (fn [guides _] (model/shown-guides guides)) (fn [vk] [::all-guides vk]))
