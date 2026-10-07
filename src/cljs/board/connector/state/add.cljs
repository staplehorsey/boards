(ns board.connector.state.add
  "Drawing a connector: press on (or near) an object, drag to another and
  release. The ends attach to the objects under them. Original:
  board.connector.state.add (BEd, nOg, W7e; main.js:220353-220400,
  449066-449131) and the connector tool's mouse handler (main.js:490287).
  Escape while drawing cancels it. A connector attaches to a block of an
  object, a table's cell, rather than to the whole object (:from-block-id,
  :to-block-id). Before the press, the pointer over an object shows where the
  connector would start (preadd-connector-move: the guides of its snapped
  point)."
  (:require [board.group.state :as group]
            [app.transit :as transit]
            [board.connector.model :as model]
            [board.grid.state :as grid]
            [board.group.object.state]
            [board.guides.model :as guides]
            [board.guides.state]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.toggle]
            [board.hover.state :as hover]
            [board.input.state :as input]
            [board.object.model.default-style :as style-model]
            [board.object.state.default-style :as default-style]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state.user-items :as user-items]
            [theme.state]
            [uni.core.str-index :as str-index]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::new-connector)

(flow/reg-sub ::user-connector-mode
              (fn [settings] (if (= :straight (:connector-mode settings)) :straight :elbow))
              [:items.state.user-items/settings-item-data])

(defn set-user-connector-mode
  "Original: qEd."
  [db mode]
  (user-items/update-settings-item db assoc :connector-mode mode))

(flow/reg-event ::set-user-connector-mode set-user-connector-mode)
(flow/reg-sub ::connector-id (fn [root _] (:id root)) [::root])

(defn connectable? [object]
  (not= :connector (get-in object [:data :object-type])))

(defn- snap-distance [db vk] (flow/sub db :board.guides.state/snap-distance vk))

(defn snap-end
  "Snaps an end moved to `pos` to the snap points of `object` (the one near
  it; of every object in view, with the connectors' runs, without one) and
  to `other` (the other end's position), else to the grid; held ` (no-snap)
  leaves it. Original: dEd's snapping, ZDd (L3c with TDd's points, the
  active snap points of the moving anchor's only-object-id)."
  [db vk pos object other]
  (if (flow/sub db :board.guides.state.toggle/no-snap?)
    pos
    (guides/snap-pos pos (snap-distance db vk)
                     (cons other (alignment/active-snap-points db vk :only-object-id (:item-id object)
                                                               :connector-edges? true))
                     (flow/sub db ::grid/grid-size vk))))

(defn- snap-start
  "Snaps the press to the pressed object's snap points, else to the grid.
  Original: BEd's L3c."
  [db vk pos object]
  (if (flow/sub db :board.guides.state.toggle/no-snap?)
    pos
    (guides/snap-pos pos (snap-distance db vk) (when object (guides/object-snap-points object))
                     (flow/sub db ::grid/grid-size vk))))

(defn abs->rel
  "`pos` relative to `rect`, the middle when on its (floored) center line.
  Original: abs->rel (cEd, W5b)."
  [{:keys [x y]} rect]
  (let [{rx :x ry :y :keys [width height]} rect]
    (cond-> {:rx (if (zero? width) 0 (/ (- x rx) width)) :ry (if (zero? height) 0 (/ (- y ry) height))}
      (= x (js/Math.floor (+ rx (/ width 2)))) (assoc :rx 0.5)
      (= y (js/Math.floor (+ ry (/ height 2)))) (assoc :ry 0.5))))

(defmulti object-rel
  "`pos` relative to the object an end attaches to: the same as `abs->rel`
  unless the type has its own rule (an actor's lifeline locks the end's
  height). Original: abs->rel (cEd) by the object's type."
  (fn [_pos object] (get-in object [:data :object-type])))
(defmethod object-rel :default [pos object] (abs->rel pos (get-in object [:data :rect])))

(defn end
  "An end at `pos`, attached to `object` if any, or to its block at `pos`
  (the object comes with the block's rect). Original: sEd."
  [pos object]
  (if object
    (let [block (or (:block-id object) (model/block-id-at object pos))
          o (if (:block-id object) object (model/block-object object block))]
      (cond-> {:pos pos :object o :rel (object-rel pos o)}
        (:block-id o) (assoc :block-id (:block-id o))))
    {:pos pos}))

(defn near-object
  "The connectable object at or near board point `pos` (not connector
  `id`). Original: :board.hover.state/top-near-object with uEd."
  [db vk pos id]
  (hover/top-near-object-at db (:file-id vk) pos
                            #(and (connectable? %) (not= id (:item-id %)) (hover/not-group? %))))

(defn- ancestry
  "`object`'s id and its parents' ids, innermost first. Original: uJ."
  [db file-id object]
  (loop [id (:item-id object) out []]
    (if (and id (not (some #{id} out)))
      (recur (get-in db [:items file-id :woc :items id :data :parent-object-id]) (conj out id))
      out)))

(defn- connector-parent
  "The object a new connector goes in: between two objects, the innermost
  one holding both (one of them, when it holds the other); with one end
  attached, the entered group, else (once routed, see `preview`) the object
  around it. Original: fHc on :connector (X0d, tM, rEc)."
  [db {:keys [file-id] :as vk} from to]
  (cond
    (and from to) (when-not (= (:item-id from) (:item-id to))
                    (let [theirs (set (ancestry db file-id to))]
                      (some theirs (ancestry db file-id from))))
    (or from to) (flow/sub db :board.group.object.state/active-group-id vk)
    :else nil))

(defn- with-surrounding-parent
  "A routed connector with one end attached and no entered group goes in the
  object around it (rEc)."
  [db vk connector from to]
  (if (and (or (:object from) (:object to)) (not (and (:object from) (:object to)))
           (nil? (get-in connector [:data :parent-object-id])))
    (let [items (get-in db [:items (:file-id vk) :woc :items])
          p (group/calc-parent-id items connector)]
      (cond-> connector p (assoc-in [:data :parent-object-id] p)))
    connector))

(defn preview
  "The connector being drawn, or one between two ends (`end`'s result); its
  ends :internal (from-internal?/to-internal?) while drawn inside the object
  it starts on."
  [db {:keys [file-id] :as vk} {:keys [id from to connector-type from-internal? to-internal?]}]
  (let [data (cond-> {:object-type :connector
                      :connector-type (or connector-type (flow/sub db ::user-connector-mode))
                      :to-endpoint :arrow
                      :style {:color :silver}
                      :points []
                      :text-rect nil
                      :content {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content []}}
                      :v 91
                      :hitboxes nil
                      :ref-item-deps nil
                      :from-pos (:pos from)
                      :to-pos (:pos to)}
               (:object from) (assoc :from-id (:item-id (:object from)) :from-rel (:rel from)
                                     :from-object-type (get-in from [:object :data :object-type]))
               (:block-id from) (assoc :from-block-id (:block-id from))
               (:object to) (assoc :to-id (:item-id (:object to)) :to-rel (:rel to)
                                   :to-object-type (get-in to [:object :data :object-type]))
               (:block-id to) (assoc :to-block-id (:block-id to))
               from-internal? (assoc :from-internal? true)
               to-internal? (assoc :to-internal? true)
               (connector-parent db vk (:object from) (:object to))
               (assoc :parent-object-id (connector-parent db vk (:object from) (:object to))))]
    (with-surrounding-parent db vk
     (model/route (cond-> (default-style/with-default-style db {:item-id id :parent-id file-id :item-type :object :data data})
                   ;; Add like this: the style of the connector it was picked on.
                   (::like-this db) (style-model/apply-default-style (::like-this db)))
                 (:object from) (:object to)
                 (flow/sub db :theme.state/theme file-id)
                 (model/items-siblings (get-in db [:items file-id :woc :items])))
     from to)))

(defn- show
  "The connector being drawn as the shown placeholder. Original: sN with
  :visible? true."
  [db vk nc]
  (placeholder/update-placeholder-object db (preview db vk nc) :visible? true))

(defn preadd-connector-move
  "The pointer moves with the connector tool and no connector yet: over an
  object, where the connector would start (snapped to its block's points),
  shown by the guides through it. Original: preadd-connector-move."
  [db vk {:keys [page-xy]}]
  (if (::new-connector db)
    db
    (let [pos (flow/sub db ::viewport/window->board-pos vk page-xy)
          object (near-object db vk pos nil)
          block (some-> object (model/block-object (model/block-id-at object pos)))]
      (if block
        (assoc db ::preadd {:pos (select-keys (snap-start db vk pos block) [:x :y])
                            :points (guides/object-snap-points block)})
        (dissoc db ::preadd)))))

(defn- preadd-leave [db & _] (dissoc db ::preadd))

(defmethod tool-views/tool-mouse-move :connector [db _ vk info] (preadd-connector-move db vk info))
(defmethod tool-views/tool-mouse-leave :connector [db _ _ _] (preadd-leave db))

(defn add-connector-start
  "A press with the connector tool: the connector starts there, attached to
  the object pressed on (or near), both ends inside it for now. Original:
  BEd."
  [db vk {:keys [start-pos from-object connector-type]}]
  (let [from-object (some-> from-object (model/block-object (model/block-id-at from-object start-pos)))
        from (end (snap-start db vk start-pos from-object) from-object)
        nc {:id (random-uuid) :from from :to {:pos start-pos} :last-pos start-pos
            :viewport-key vk :connector-type (or connector-type (flow/sub db ::user-connector-mode))
            :from-internal? (boolean from-object) :to-internal? (boolean from-object)}]
    (-> (assoc db ::new-connector nc)
        (dissoc ::preadd)
        (show vk nc))))

(flow/reg-event ::add-connector-start add-connector-start)

(defn- moved-to
  "The connector being drawn with its end at board point `pos`: attached to
  the object near it, snapped, and still internal while it stays in the
  object it started on. Original: xEd with dEd."
  [db vk {:keys [id from] :as nc} pos]
  (let [object (near-object db vk pos id)
        other (model/end-center (:object from) (:rel from) (:pos from))
        to (end (select-keys (snap-end db vk pos object other) [:x :y]) object)
        to-center (model/end-center (:object to) (:rel to) (:pos to))
        from-object (:object from)]
    (assoc nc :to to :last-pos pos
           :from-internal? (boolean (and (:from-internal? nc) from-object
                                         (let [{:keys [x y width height]} (get-in from-object [:data :rect])]
                                           (and (<= x (:x to-center) (+ x width)) (<= y (:y to-center) (+ y height))))))
           :to-internal? (boolean (and (:to-internal? nc) object
                                       (or (= (:item-id object) (:item-id from-object))
                                           (= (get-in from-object [:data :parent-object-id]) (:item-id object))))))))

(defn add-connector-move
  "Original: nOg."
  [db vk page-xy]
  (if-let [nc (::new-connector db)]
    (let [nc (moved-to db vk nc (flow/sub db ::viewport/window->board-pos vk page-xy))]
      (-> (assoc db ::new-connector nc)
          (show vk nc)))
    db))

(flow/reg-event ::add-connector-move add-connector-move)

(defn add-connector-cancel
  "Original: CEd."
  [db _vk]
  (if (::new-connector db)
    (-> (dissoc db ::new-connector)
        (placeholder/set-placeholder-visible false))
    db))

(flow/reg-event ::add-connector-cancel add-connector-cancel)

(def ^:private click-offset
  "Where a connector clicked rather than drawn ends, from its start. Original: wEd."
  {:x 0 :y 96})

(defn add-connector-finish
  "Adds the connector (a click adds one going 96 down), selects it and opens
  its label. Original: W7e (xEd with :finish?)."
  [db vk]
  (if-let [nc (::new-connector db)]
    (let [board-id (:file-id vk)
          index (get-in db [:items board-id :woc :object-index])
          nc (moved-to db vk nc (:last-pos nc))
          c (preview db vk nc)
          {:keys [from-pos to-pos points]} (:data c)
          c (if (and from-pos to-pos (= (:x from-pos) (:x to-pos)) (= (:y from-pos) (:y to-pos)) (empty? points))
              (preview db vk (assoc-in nc [:to :pos] (merge-with + (select-keys from-pos [:x :y]) click-offset)))
              c)
          c (-> c
                (assoc :created (transit/now))
                (assoc-in [:data :order] (vindex/key-at-end (or index (vindex/empty-index)))))
          db (-> (dissoc db ::new-connector ::like-this)
                 (placeholder/update-placeholder-object nil :visible? false)
                 (upd/update-object c))]
      (-> (selection/select-object db vk c)
          (undo/reg-checkpoint :operation :undo/add)
          (input/set-input-object-id (:item-id c) vk :force? true :first-edit? true)
          (tool/unset-pri-tool)))
    db))

(flow/reg-event ::add-connector-finish add-connector-finish)

(defonce ^:private drag-listeners
  ;; The window listeners of the connector being drawn. Original: pOg.
  (atom nil))

(defn- remove-listeners! []
  (doseq [[t h] @drag-listeners] (.removeEventListener js/window t h))
  (reset! drag-listeners nil))

(defn cancel!
  "Escape while drawing a connector: drops it and leaves the tool.
  Original: uVg's :add-connector case (rOg, CEd)."
  [vk]
  (remove-listeners!)
  (flow/dispatch ::add-connector-cancel vk)
  (flow/dispatch :board.tool.state/unselect-tool {:shortcut "esc"}))

(defn start!
  "A press with the connector tool. Original: the :connector tool-mouse-down."
  [vk ^js e]
  (when (zero? (.-button e))
    (let [db @flow/app-db
          page-xy {:x (.-pageX e) :y (.-pageY e)}
          pos (flow/sub db ::viewport/window->board-pos vk page-xy)
          from-object (near-object db vk pos nil)
          listeners drag-listeners]
      (flow/dispatch-sync ::add-connector-start vk {:start-pos pos :from-object from-object})
      (reset! listeners
              {"mousemove" (fn [^js e] (flow/dispatch-sync ::add-connector-move vk {:x (.-pageX e) :y (.-pageY e)} :quiet))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (remove-listeners!)
                             (flow/dispatch-sync ::add-connector-finish vk)))})
      (doseq [[t h] @listeners] (.addEventListener js/window t h))
      (.stopPropagation e)
      nil)))

(defmethod tool-views/tool-mouse-down :connector [_ vk e] (start! vk e))
