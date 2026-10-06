(ns board.connector.state.move-anchor
  "Dragging a selected connector's end onto another spot or object, moving
  its waypoints and adding new ones. Original:
  board.connector.state.move-anchor (CLg, gLg, kLg) and the anchor drag of
  board.connector.views.selection (JLg, dIh, fIh, gIh, hIh)."
  (:require [app.context-menu.state]
            [app.transit :as transit]
            [board.canvas.pointer.handle :as handle]
            [board.canvas.pointer.views]
            [board.connector.model :as model]
            [board.connector.state]
            [board.connector.state.add :as add]
            [board.input.state]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(def ^:private move-anchor-tool "Original: GLg." {:type :move-anchor :cursor "grabbing"})

(defn- end-keys [end]
  (case end
    :from {:id :from-id :rel :from-rel :pos :from-pos :type :from-object-type}
    :to {:id :to-id :rel :to-rel :pos :to-pos :type :to-object-type}))

(defn- object-of [db id] (when id (items/get-item db id)))

(defn moved-connector
  "`connector` with its `end` moved to `pos`, attached to the object near
  it, snapped to that object and to the other end (add/snap-end).
  Original: dEd for an end."
  [db vk connector end pos]
  (let [{:keys [item-id data]} connector
        object (add/near-object db vk pos item-id)
        {oid :id orel :rel opos :pos} (end-keys (if (= end :from) :to :from))
        other (model/end-center (object-of db (get data oid)) (get data orel) (get data opos))
        e (add/end (select-keys (add/snap-end db vk pos object other) [:x :y]) object)
        ks (end-keys end)
        data (cond-> (-> data
                         (dissoc (:id ks) (:rel ks) (:type ks) (if (= end :from) :from-internal? :to-internal?))
                         (assoc (:pos ks) (:pos e)))
               (:object e) (assoc (:id ks) (:item-id (:object e)) (:rel ks) (:rel e)
                                  (:type ks) (get-in e [:object :data :object-type])))
        c (assoc connector :data data)]
    (model/route c (object-of db (:from-id data)) (object-of db (:to-id data))
                 (flow/sub db :theme.state/theme (:file-id vk))
                 (model/items-siblings (get-in db [:items (:file-id vk) :woc :items])))))

(defn- moved-waypoint
  "`connector` with waypoint `i` at `pos`. Original: update-connector-segment
  (gLg) for a waypoint, which takes the pointer as it is."
  [db vk connector i pos]
  (let [data (:data connector)
        c (update-in connector [:data :points i] merge (select-keys pos [:x :y]))]
    (model/route c (object-of db (:from-id data)) (object-of db (:to-id data))
                 (flow/sub db :theme.state/theme (:file-id vk))
                 (model/items-siblings (get-in db [:items (:file-id vk) :woc :items])))))

(defn- with-new-waypoint
  "`connector` with a waypoint added at `pos`, in order along its path, and
  that waypoint's anchor. Original: eLg and fLg."
  [connector pos]
  (let [offset (model/nearest-offset (get-in connector [:data :cont-path]) pos)
        points (get-in connector [:data :points])
        i (count (filter #(>= offset (:offset %)) points))
        anchor {:x (:x pos) :y (:y pos) :offset offset :segment i}]
    [(assoc-in connector [:data :points]
               (vec (map-indexed (fn [j p] (assoc p :segment j))
                                 (concat (take i points) [anchor] (drop i points)))))
     anchor]))

(defn update-connector-segment
  "Moves anchor `segment` of connector `id` by `delta`: an attached end
  slides within its object, a free end or a waypoint moves. Original: gLg
  with a :delta (dEd)."
  [db vk id segment {:keys [delta]}]
  (let [connector (items/get-item db id)
        data (:data connector)
        add (fn [p] (-> p (update :x + (:x delta 0)) (update :y + (:y delta 0))))]
    (if-not connector
      db
      (let [c (if (number? segment)
                (update-in connector [:data :points segment] add)
                (let [{:keys [id rel pos]} (end-keys segment)
                      object (object-of db (get data id))
                      rect (get-in object [:data :rect])]
                  (if (and object (get data rel))
                    (let [p (add (model/end-pos rect (get data rel)))]
                      (update connector :data assoc rel (cond-> (add/object-rel p object) (:locked? (get data rel)) (dissoc :a)) pos p))
                    (update-in connector [:data pos] add))))]
        (upd/update-object db (model/route c (object-of db (get-in c [:data :from-id])) (object-of db (get-in c [:data :to-id]))
                                           (flow/sub db :theme.state/theme (:file-id vk))
                 (model/items-siblings (get-in db [:items (:file-id vk) :woc :items]))))))))

(flow/reg-event ::update-connector-segment update-connector-segment)

(flow/reg-sub ::moving-anchor
              ;; Original: A2c (:board.connector.state.status/moving-anchor).
              ::moving)

(defn anchor-start
  "Original: dIh."
  [db _vk id segment start-pos]
  (-> (assoc db ::moving {:id id :segment segment :start start-pos :moved? false})
      (tool/select-sec-tool (cond-> move-anchor-tool (#{:from :to} segment) (assoc :connect-to-highlight? true)))))

(defn- axis-locked
  "With shift, `pos` kept on the start's row or column, whichever is nearer.
  Original: pOf."
  [pos start]
  (if (< (js/Math.abs (- (:x pos) (:x start))) (js/Math.abs (- (:y pos) (:y start))))
    (assoc pos :x (:x start))
    (assoc pos :y (:y start))))

(defn anchor-update
  "Moves the anchor once the pointer has gone 5px: an end re-attaches, a
  waypoint follows, and a handle between two anchors adds a waypoint there.
  Original: fIh (with CLg)."
  [db vk page-xy shift?]
  (if-let [{:keys [id segment start moved?]} (::moving db)]
    (let [s (flow/sub db ::viewport/window->board-pos vk start)
          pos (cond-> (flow/sub db ::viewport/window->board-pos vk page-xy) shift? (axis-locked s))
          moved? (or moved? (<= 5 (js/Math.abs (- (:x pos) (:x s)))) (<= 5 (js/Math.abs (- (:y pos) (:y s)))))
          connector (items/get-item db id)]
      (cond
        (not (and moved? connector)) db
        (#{:from :to} segment) (-> (assoc-in db [::moving :moved?] true)
                                   (upd/update-object (moved-connector db vk connector segment pos)))
        (number? segment) (-> (assoc-in db [::moving :moved?] true)
                              (upd/update-object (moved-waypoint db vk connector segment pos)))
        :else (let [[c anchor] (with-new-waypoint connector pos)
                    i (:segment anchor)]
                (-> (assoc db ::moving {:id id :segment i :start start :moved? true})
                    (upd/update-object (moved-waypoint db vk c i pos))
                    (as-> db (selection/select-connector-anchor db vk (items/get-item db id) anchor))))))
    db))

(defn anchor-finish
  "Original: gIh (with kLg)."
  [db _vk]
  (let [{:keys [id moved?]} (::moving db)
        db (-> (dissoc db ::moving) (tool/unselect-sec-tool))]
    (if moved?
      (undo/reg-checkpoint db :selected-object-ids #{id} :operation :undo/move-anchor)
      db)))

(defn anchor-cancel
  "Escape: the drag leaves nothing behind. Original: the cancel of JLg."
  [db _vk]
  (-> (dissoc db ::moving) (tool/unselect-sec-tool)))

(defn- drag!
  "Runs the drag of anchor `segment` of connector `id` from window point
  `start` as handle actions, until the release; then `on-moved` if it
  moved. With the press `e` the pointer runner owns the drag (Escape cancels
  it); without one (a connector dragged out of a quick-add arrow) it listens
  itself. Original: JLg."
  [vk id segment start e & {:keys [moved? on-moved]}]
  (let [move-action (fn [^js e] [anchor-update vk {:x (.-pageX e) :y (.-pageY e)} (.-shiftKey e)])]
    (if e
      (handle/start! vk e {:start [anchor-start vk id segment start]
                           :move move-action
                           :finish [anchor-finish vk]
                           :cancel [anchor-cancel vk]
                           :before-finish #(get-in @flow/app-db [::moving :moved?])
                           :after-finish (fn [moved?] (when (and moved? on-moved) (on-moved)))})
      (let [listeners (atom nil)
            handle-id (random-uuid)]
        (flow/dispatch-sync :board.canvas.pointer.handle/run-action vk handle-id
                            [anchor-start vk id segment start])
        (when moved? (swap! flow/app-db assoc-in [::moving :moved?] true))
        (reset! listeners
                {"mousemove" (fn [^js e]
                               (flow/dispatch-sync :board.canvas.pointer.handle/run-action vk handle-id
                                                   (move-action e) :quiet))
                 "mouseup" (fn [^js e]
                             (when (zero? (.-button e))
                               (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                               (let [moved? (get-in @flow/app-db [::moving :moved?])]
                                 (flow/dispatch-sync :board.canvas.pointer.handle/finish vk handle-id
                                                     [anchor-finish vk] nil)
                                 (when (and moved? on-moved) (on-moved)))
                               (flow/dispatch :board.canvas.pointer.views/stop-auto-pan vk)))})
        (doseq [[t h] @listeners] (.addEventListener js/window t h))))))

(defn start-drag!
  "A press on a selected connector's anchor handle (an end, a waypoint, or
  between two anchors): the drag runs as handle actions; the press selects
  the anchor and closes any context menu. Original: KLg with JLg and iIh."
  [vk id anchor ^js e]
  (when (zero? (.-button e))
    (.preventDefault e)
    (.stopPropagation e)
    (let [db @flow/app-db
          object (items/get-item db id)
          segment (:segment anchor)]
      (drag! vk id segment {:x (.-pageX e) :y (.-pageY e)} e)
      (when (flow/sub db :board.input.state/input-active?)
        (flow/dispatch :board.input.state/unset-input-object-id :quiet))
      ;; A handle between anchors selects nothing until it is dragged (iIh).
      (when (some? segment)
        (flow/dispatch :board.selection.state/select-connector-anchor vk object anchor :quiet))
      (flow/dispatch :app.context-menu.state/hide-menu))))

(defn- side-rel
  "The rel of the middle of `object`'s side `dir`, leaving along its axis.
  Original: l1d for the :from end."
  [dir]
  (case dir
    :up {:rx 0.5 :ry 0 :a :y}
    :down {:rx 0.5 :ry 1 :a :y}
    :left {:rx 0 :ry 0.5 :a :x}
    :right {:rx 1 :ry 0.5 :a :x}))

(defn add-connector-out
  "Adds a connector from `object`'s side `dir` to board point `pos`, its id
  `id`. Original: aMg's new connector."
  [db vk object dir pos id]
  (let [rel (side-rel dir)
        index (get-in db [:items (:file-id vk) :woc :object-index])
        c (-> (add/preview db vk {:id id
                                  :from {:pos (model/end-pos (get-in object [:data :rect]) rel) :object object :rel rel}
                                  :to {:pos pos}})
              (assoc-in [:data :connector-type] :elbow)
              (assoc :created (transit/now))
              (assoc-in [:data :order] (vindex/key-at-end (or index (vindex/empty-index)))))]
    (upd/update-object db c)))

(flow/reg-event ::add-connector-out add-connector-out)

(defn drag-out!
  "Dragging a quick-add arrow of `object` past 5px: a connector comes out of
  side `dir` and its end follows the pointer; once placed it is selected
  and its label opens. Original: aMg."
  [vk object dir page-xy]
  (let [id (random-uuid)
        pos (-> (flow/sub @flow/app-db ::viewport/window->board-pos vk page-xy)
                (update :x js/Math.round) (update :y js/Math.round))]
    (flow/dispatch-sync ::add-connector-out vk object dir pos id)
    (drag! vk id :to page-xy nil
           :moved? true
           :on-moved (fn []
                       (let [c (items/get-item @flow/app-db id)]
                         (flow/dispatch :board.selection.state/select-object vk c)
                         (flow/dispatch :board.input.state/set-input-object-id id vk :force? true))))))

(defn remove-waypoint!
  "A double click on a waypoint's handle removes it. Original: KLg's
  on-double-click."
  [vk id segment ^js e]
  (.stopPropagation e)
  (when (number? segment)
    (flow/dispatch :board.selection.state/unselect-connector-anchor vk)
    (flow/dispatch :board.connector.state/remove-connector-segment id segment)
    (flow/dispatch :board.undo.state/reg-checkpoint :selected-object-ids #{id} :operation :undo/delete)))
