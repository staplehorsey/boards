(ns board.connector.state.add
  "Drawing a connector: press on (or near) an object, drag to another and
  release. The ends attach to the objects under them. Original:
  board.connector.state.add (BEd, nOg, W7e; main.js:220353-220400,
  449066-449131) and the connector tool's mouse handler (main.js:490287).
  Escape while drawing cancels it.
  TODO(port): blocks inside objects (table cells), the preview arrow before
  the press (preadd-connector-move)."
  (:require [app.transit :as transit]
            [board.connector.model :as model]
            [board.grid.state :as grid]
            [board.group.object.state]
            [board.guides.model :as guides]
            [board.guides.state]
            [board.hover.state :as hover]
            [board.input.state :as input]
            [board.object.model.default-style :as style-model]
            [board.object.state.default-style :as default-style]
            [board.object.state.transient :as transient]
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

(defn snap-end
  "Snaps `pos` to the object's center lines or edges, else to the grid.
  Original: L3c with the object's snap points."
  [db vk pos object]
  (let [grid-size (flow/sub db ::grid/grid-size vk)
        zoom (flow/sub db ::viewport/zoom vk)
        dist (flow/sub db :board.guides.state/snap-distance vk)
        points (when object (guides/rect-snap-points (get-in object [:data :rect])))
        r (guides/snap-rect (assoc pos :width 0 :height 0) dist points grid-size)]
    (select-keys r [:x :y])))

(defn end
  "An end at `pos`, attached to `object` if any."
  [pos object]
  (if object
    (let [{:keys [x y width height]} (get-in object [:data :rect])]
      {:pos pos :object object :rel {:rx (/ (- (:x pos) x) width) :ry (/ (- (:y pos) y) height)}})
    {:pos pos}))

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
  attached, the entered group. Original: fHc on :connector (X0d).
  TODO(port): with one end attached outside a group, the object around the
  connector (rEc)."
  [db {:keys [file-id] :as vk} from to]
  (cond
    (and from to) (when-not (= (:item-id from) (:item-id to))
                    (let [theirs (set (ancestry db file-id to))]
                      (some theirs (ancestry db file-id from))))
    (or from to) (flow/sub db :board.group.object.state/active-group-id vk)
    :else nil))

(defn preview
  "The connector being drawn, or one between two ends (`end`'s result)."
  [db {:keys [file-id] :as vk} {:keys [id from to]}]
  (let [data (cond-> {:object-type :connector
                      :connector-type (flow/sub db ::user-connector-mode)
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
               (:object to) (assoc :to-id (:item-id (:object to)) :to-rel (:rel to)
                                   :to-object-type (get-in to [:object :data :object-type]))
               (connector-parent db vk (:object from) (:object to))
               (assoc :parent-object-id (connector-parent db vk (:object from) (:object to))))]
    (model/route (cond-> (default-style/with-default-style db {:item-id id :parent-id file-id :item-type :object :data data})
                   ;; Add like this: the style of the connector it was picked on.
                   (::like-this db) (style-model/apply-default-style (::like-this db)))
                 (:object from) (:object to)
                 (flow/sub db :theme.state/theme file-id))))

(defn add-connector-start
  "Original: BEd."
  [db vk {:keys [start-pos from-object]}]
  (let [from (end (snap-end db vk start-pos from-object) from-object)]
    (assoc db ::new-connector {:id (random-uuid) :from from :to from :viewport-key vk :moved? false})))

(flow/reg-event ::add-connector-start add-connector-start)

(defn add-connector-move
  "The connector being drawn is the placeholder object, which the canvas
  draws above everything. Original: nOg (xEd, update-placeholder-object)."
  [db vk page-xy]
  (if-let [{:keys [from id] :as nc} (::new-connector db)]
    (let [pos (flow/sub db ::viewport/window->board-pos vk page-xy)
          object (hover/top-object-at db (:file-id vk) pos
                                      #(and (connectable? %) (not= id (:item-id %)) (hover/not-group? %)))
          to (end (snap-end db vk pos object) object)
          nc (assoc nc :to to :moved? (or (:moved? nc) (not= (:pos to) (:pos from))))
          c (preview db vk nc)]
      (-> (assoc db ::new-connector nc)
          (transient/upsert c)
          (placeholder/update-placeholder-object c :visible? true)))
    db))

(flow/reg-event ::add-connector-move add-connector-move)

(defn add-connector-cancel
  "Original: CEd."
  [db vk]
  (if-let [{:keys [id]} (::new-connector db)]
    (-> (dissoc db ::new-connector)
        (transient/remove-object {:parent-id (:file-id vk) :item-id id})
        (placeholder/update-placeholder-object nil))
    db))

(flow/reg-event ::add-connector-cancel add-connector-cancel)

(defn add-connector-finish
  "Adds the connector, selects it and opens its label. Original: W7e."
  [db vk]
  (if-let [{:keys [moved?] :as nc} (::new-connector db)]
    (if-not moved?
      (add-connector-cancel db vk)
      (let [board-id (:file-id vk)
            index (get-in db [:items board-id :woc :object-index])
            c (-> (preview db vk nc)
                  (assoc :created (transit/now))
                  (assoc-in [:data :order] (vindex/key-at-end (or index (vindex/empty-index)))))
            db (-> (dissoc db ::new-connector ::like-this)
                   (placeholder/update-placeholder-object nil)
                   (upd/update-object c))]
        (-> (selection/select-object db vk c)
            (undo/reg-checkpoint :operation :undo/add)
            (input/set-input-object-id (:item-id c) vk :force? true :first-edit? true)
            (tool/unset-pri-tool))))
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
          from-object (hover/top-object-at db (:file-id vk) pos #(and (connectable? %) (hover/not-group? %)))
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
