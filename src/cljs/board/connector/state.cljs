(ns board.connector.state
  "The connector tool. Original: COg and the :connector pri-tool (main.js:455964-456000)."
  (:require [board.connector.state.label]
            [board.connector.model :as model]
            [board.connector.state.add :as add]
            [board.object.model.default-style :as style-model]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [board.viewport.state]
            [board.tool.state :as tool]
            [items.state :as items]
            [reagent.ratom]
            [theme.state]
            [uni.flow :as flow]))

(defn- connector-mode
  "The saved mode, reactively while rendering (the toolbar follows it)."
  []
  (if reagent.ratom/*ratom-context*
    (flow/<sub ::add/user-connector-mode)
    (flow/sub @flow/app-db ::add/user-connector-mode)))

(defmethod tool/pri-tool :connector [k]
  ;; The icon follows the saved mode (pEd).
  {:key k :type :connector :icon (if (= :straight (connector-mode)) :connector-straight-20 :connector-elbow-20)
   :tooltip "Connector" :shortcut ["C"] :no-object-select? true
   :cursor "url('/s/images/cursor-connector_a06d0d05acc77b3282d3df1c9962129b.svg') 11 11, crosshair"})

(defn select-connector-tool
  "Selects the connector tool; when it is already active, switches between
  elbow and straight lines, unless a connector is being drawn (shown as the
  placeholder, R2c). Original: COg."
  [db & _]
  (if (= :connector (:key (flow/sub db ::tool/active-pri-tool)))
    (if (flow/sub db :board.placeholder.state/placeholder-visible?)
      db
      (flow/dispatch-next db ::add/set-user-connector-mode
                          (if (= :elbow (flow/sub db ::add/user-connector-mode)) :straight :elbow)))
    (-> (tool/select-pri-tool (dissoc db ::add/like-this) :connector)
        ;; Its placeholder starts hidden (V0d, :visible? false).
        (placeholder/set-placeholder-visible false))))

(flow/reg-event ::select-connector-tool select-connector-tool)

(defn add-like-this
  "Selects the connector tool to draw connectors styled like connector `id`
  (its endpoints and style). Original: $0d."
  [db id]
  (if-let [o (items/get-item db id)]
    (-> (tool/select-pri-tool db :connector :duplicate? true)
        (assoc ::add/like-this (dissoc (style-model/default-style-data o) :rect)))
    db))

(flow/reg-event ::add-like-this add-like-this)

(defn remove-connector-segment
  "Removes anchor `segment` (:from, :to or a waypoint's index) of connector
  `id`; a connector without waypoints goes altogether. Original: S0d."
  [db id segment]
  (let [o (items/get-item db id)
        points (get-in o [:data :points])]
    (cond
      (nil? o) db
      (empty? points) (del/delete-object db o)
      :else (upd/update-object
             db (-> (case segment
                  :from (-> (update o :data dissoc :from-id)
                            (assoc-in [:data :from-pos] (first points))
                            (assoc-in [:data :points] (vec (rest points))))
                  :to (-> (update o :data dissoc :to-id)
                          (assoc-in [:data :to-pos] (peek (vec points)))
                          (assoc-in [:data :points] (vec (butlast points))))
                  (update-in o [:data :points]
                             (fn [ps] (into (subvec (vec ps) 0 segment) (subvec (vec ps) (inc segment))))))
                    (model/reroute #(items/get-item db %) (flow/sub db :theme.state/theme (:parent-id o)) (model/items-siblings (get-in db [:items (:parent-id o) :woc :items]))))))))

(flow/reg-event ::remove-connector-segment remove-connector-segment)

(defn move-text-update
  "Moves connector `id`'s label to where the pointer (`pos`, keeping the
  grab `offset` from the label) is nearest along the line, once it went
  10px (at the zoom) from `start`: kept as a length from the nearer end, or
  a share of the length in the middle. Original: RHh."
  [db vk id start offset pos]
  (let [zoom (flow/sub db :board.viewport.state/zoom vk)
        moving? (::moving-text? db)]
    (if-not (or moving? (<= (* 10 zoom) (js/Math.abs (- (:x pos) (:x start))))
                (<= (* 10 zoom) (js/Math.abs (- (:y pos) (:y start)))))
      db
      (let [o (items/get-item db id)
            cont (get-in o [:data :cont-path])
            len (model/path-length cont)
            at (model/nearest-offset cont {:x (+ (:x pos) (:x offset)) :y (+ (:y pos) (:y offset))})
            share (if (pos? len) (/ at len) 0.5)
            anchor (cond (or (= share 0) (= share 1)) {:rel share}
                         (<= share 0.3) {:abs at}
                         (<= 0.7 share) {:abs (- at len)}
                         :else {:rel share})]
        (-> (assoc db ::moving-text? true)
            (upd/update-object (-> (assoc-in o [:data :text-anchor] anchor)
                                   (model/reroute #(items/get-item db %) (flow/sub db :theme.state/theme (:parent-id o)) (model/items-siblings (get-in db [:items (:parent-id o) :woc :items]))))))))))

(flow/reg-event ::move-text-update move-text-update)

(defn move-text-finish
  "Original: UHh."
  [db _id]
  (let [moved? (::moving-text? db)]
    (cond-> (dissoc db ::moving-text?)
      moved? (undo/reg-checkpoint :operation :undo/move-label))))

(flow/reg-event ::move-text-finish move-text-finish)
