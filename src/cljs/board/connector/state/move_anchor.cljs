(ns board.connector.state.move-anchor
  "Dragging a selected connector's end onto another spot or object. Original:
  board.connector.state.move-anchor (CLg, gLg, kLg) and the anchor drag of
  board.connector.views.selection (JLg, dIh, fIh, gIh, hIh).
  TODO(port): waypoint and segment anchors, the original's edge snapping
  (l1d), hover highlights of the object under the end, no-snap, and
  selecting the anchor (q0c)."
  (:require [app.context-menu.state]
            [board.canvas.pointer.handle]
            [board.canvas.pointer.views]
            [board.connector.model :as model]
            [board.connector.state.add :as add]
            [board.hover.state :as hover]
            [board.input.state]
            [board.object.state.upd :as upd]
            [board.selection.state]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [theme.state]
            [uni.flow :as flow]))

(def ^:private move-anchor-tool "Original: GLg." {:type :move-anchor :cursor "grabbing"})

(defn- end-keys [end]
  (case end
    :from {:id :from-id :rel :from-rel :pos :from-pos :type :from-object-type}
    :to {:id :to-id :rel :to-rel :pos :to-pos :type :to-object-type}))

(defn- rect-of [db id] (when id (get-in (items/get-item db id) [:data :rect])))

(defn moved-connector
  "`connector` with its `end` moved to `pos`, attached to the object there."
  [db vk connector end pos]
  (let [{:keys [item-id data]} connector
        other (if (= end :from) (:to-id data) (:from-id data))
        object (hover/top-object-at db (:file-id vk) pos
                                    #(and (add/connectable? %) (not= item-id (:item-id %)) (hover/not-group? %)
                                          (not= other (:item-id %))))
        e (add/end (add/snap-end db vk pos object) object)
        ks (end-keys end)
        data (cond-> (-> data
                         (dissoc (:id ks) (:rel ks) (:type ks))
                         (assoc (:pos ks) (:pos e)))
               (:object e) (assoc (:id ks) (:item-id (:object e)) (:rel ks) (:rel e)
                                  (:type ks) (get-in e [:object :data :object-type])))
        c (assoc connector :data data)]
    (model/route c (rect-of db (:from-id data)) (rect-of db (:to-id data))
                 (flow/sub db :theme.state/theme (:file-id vk)))))

(flow/reg-sub ::moving-anchor
              ;; Original: A2c (:board.connector.state.status/moving-anchor).
              ::moving)

(defn anchor-start
  "Original: dIh."
  [db _vk id end start-pos]
  (-> (assoc db ::moving {:id id :end end :start start-pos :moved? false})
      (tool/select-sec-tool move-anchor-tool)))


(defn anchor-update
  "Moves the end once the pointer has gone 5px. Original: fIh (with CLg)."
  [db vk page-xy]
  (if-let [{:keys [id end start moved?]} (::moving db)]
    (let [pos (flow/sub db ::viewport/window->board-pos vk page-xy)
          s (flow/sub db ::viewport/window->board-pos vk start)
          moved? (or moved? (<= 5 (js/Math.abs (- (:x pos) (:x s)))) (<= 5 (js/Math.abs (- (:y pos) (:y s)))))
          connector (items/get-item db id)]
      (if (and moved? connector)
        (-> (assoc-in db [::moving :moved?] true)
            (upd/update-object (moved-connector db vk connector end pos)))
        db))
    db))


(defn anchor-finish
  "Original: gIh (with kLg)."
  [db _vk]
  (let [{:keys [id moved?]} (::moving db)
        db (-> (dissoc db ::moving) (tool/unselect-sec-tool))]
    (if moved?
      (undo/reg-checkpoint db :selected-object-ids #{id} :operation :undo/move-anchor)
      db)))


(defn start-drag!
  "A press on a selected connector's end handle: the drag runs as handle
  actions; the press selects the anchor and closes any context menu.
  Original: KLg with JLg and iIh."
  [vk id end ^js e]
  (when (zero? (.-button e))
    (.preventDefault e)
    (.stopPropagation e)
    (let [listeners (atom nil)
          handle-id (random-uuid)
          db @flow/app-db
          object (items/get-item db id)]
      (flow/dispatch-sync :board.canvas.pointer.handle/run-action vk handle-id
                          [anchor-start vk id end {:x (.-pageX e) :y (.-pageY e)}])
      (when (flow/sub db :board.input.state/input-active?)
        (flow/dispatch :board.input.state/unset-input-object-id :quiet))
      (flow/dispatch :board.selection.state/select-connector-anchor vk object {:segment end} :quiet)
      (flow/dispatch :app.context-menu.state/hide-menu)
      (reset! listeners
              {"mousemove" (fn [^js e]
                             (flow/dispatch-sync :board.canvas.pointer.handle/run-action vk handle-id
                                                 [anchor-update vk {:x (.-pageX e) :y (.-pageY e)}] :quiet))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                             (flow/dispatch-sync :board.canvas.pointer.handle/finish vk handle-id
                                                 [anchor-finish vk] nil)
                             ;; The handle machine ends its auto-pan on release (yVc).
                             (flow/dispatch :board.canvas.pointer.views/stop-auto-pan vk)))})
      (doseq [[t h] @listeners] (.addEventListener js/window t h)))))
