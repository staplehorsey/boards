(ns board.placeholder.state
  "The object a placement tool is about to add: it follows the pointer over
  the board, grows while dragged, and is added on release. Kept under ::root
  {:placeholder-object o :placeholder-visible? b :placeholder-dragging? b}.
  Original: board.placeholder.state (main.js:214842-214900, 446574-446650)."
  (:require [account.state.user]
            [app.transit :as transit]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.tool.state]
            [board.viewport.state]
            [red.hooks :as hooks]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root)
(flow/reg-sub ::placeholder-object (fn [root _] (:placeholder-object root)) [::root])
(flow/reg-sub ::placeholder-visible? (fn [root _] (boolean (:placeholder-visible? root))) [::root])
(flow/reg-sub ::placeholder-dragging? (fn [root _] (boolean (:placeholder-dragging? root))) [::root])
(flow/reg-sub ::placeholder-viewport-key
              ;; The focused pane's viewport shows the placeholder. Original: N2c.
              identity [:board.viewport.state/focused-pane-viewport-key])
(flow/reg-sub ::placeholder-viewport-key?
              ;; Original: O2c.
              (fn [placeholder-vk vk] (when-let [id (:viewport-id vk)] (= id (:viewport-id placeholder-vk))))
              [::placeholder-viewport-key])
(flow/reg-sub ::placeholder-visible-in?
              ;; Original: S2c.
              (fn [{:keys [here? visible?]} _vk] (and here? visible?))
              (fn [vk] {:here? [::placeholder-viewport-key? vk] :visible? [::placeholder-visible?]}))
(flow/reg-sub ::visible-placeholder-object-in
              ;; Original: V2c.
              (fn [{:keys [object visible?]} _vk] (when visible? object))
              (fn [vk] {:object [::placeholder-object] :visible? [::placeholder-visible-in? vk]}))
(flow/reg-sub ::placeholder-object-id? (fn [o id] (= id (:item-id o))) [::placeholder-object])

(defn placeholder-object [db] (get-in db [::root :placeholder-object]))

(defn set-placeholder-visible
  "Original: T2c."
  [db visible?]
  (assoc-in db [::root :placeholder-visible?] visible?))

(flow/reg-event ::set-placeholder-visible set-placeholder-visible)

(defn set-placeholder-dragging
  "Original: $2c."
  [db dragging?]
  (assoc-in db [::root :placeholder-dragging?] dragging?))

(defn render-context
  "What renderers need: the board's theme, the current user and its objects."
  [db board-id]
  {:theme (flow/sub db :theme.state/theme board-id)
   :user-id (flow/sub db :account.state.user/user-id)
   ;; Connectors re-route against the objects they join.
   :lookup #(get-in db [:items board-id :woc :items %])})

(defn- positioned? [object]
  (let [{:keys [x y]} (get-in object [:data :rect])]
    (and (number? x) (number? y))))

(defn update-placeholder-object
  "Sets (or with nil clears) the placeholder object, rendered once it has a
  position. Original: sN.
  TODO(port): the placeholder's parent (hover frame, active group), drawing
  the preview sprite (RI), on-update-placeholder per type."
  [db object & {:keys [visible?]}]
  (let [object (if (and object (positioned? object))
                 (render/render-object object (render-context db (:parent-id object)))
                 object)
        db (if object
             (assoc-in db [::root :placeholder-object] object)
             (update db ::root dissoc :placeholder-object))]
    (if (some? visible?) (set-placeholder-visible db visible?) db)))

(flow/reg-event ::update-placeholder-object update-placeholder-object)

(defn- contained? [inner outer]
  (and inner outer
       (<= (:x outer) (:x inner)) (<= (+ (:x inner) (:width inner)) (+ (:x outer) (:width outer)))
       (<= (:y outer) (:y inner)) (<= (+ (:y inner) (:height inner)) (+ (:y outer) (:height outer)))))

(defmulti adopts-children?
  "Whether an object added around others becomes their parent."
  (fn [object] (get-in object [:data :object-type])))
(defmethod adopts-children? :default [_] false)
(defmethod adopts-children? :shape [_] true)
(defmethod adopts-children? :frame [_] true)

(defn- adopt-children
  "Objects inside the added object's rect, whose parent it now is. Original:
  VJ with :add-children? (sync-parent, board.parent.state.index).
  TODO(port): the original's exact containment rules (frames, groups,
  connectors whose ends are inside)."
  [db {:keys [parent-id item-id] :as object}]
  (if (adopts-children? object)
    (let [r (get-in object [:data :rect])
          parent (get-in object [:data :parent-object-id])]
      (reduce (fn [db o]
                (if (and (not= item-id (:item-id o)) (not (:deleted o))
                         (= parent (get-in o [:data :parent-object-id]))
                         (contained? (get-in o [:data :rect]) r))
                  (upd/update-object db (assoc-in o [:data :parent-object-id] item-id))
                  db))
              db (vals (get-in db [:items parent-id :woc :items]))))
    db))

(defmulti on-add-placeholder
  "The placeholder as it gets added. Original: b3c."
  (fn [object _db] (get-in object [:data :object-type])))
(defmethod on-add-placeholder :default [object _] object)

(defn add-placeholder-object
  "Adds the placeholder to its board and clears it. Original: d3c/a3c."
  [db]
  (if-let [object (placeholder-object db)]
    (let [board-id (:parent-id object)
          index (get-in db [:items board-id :woc :object-index])
          object (-> object
                     (assoc :created (transit/now))
                     (assoc-in [:data :order] (vindex/key-at-end (or index (vindex/empty-index))))
                     (on-add-placeholder db)
                     (render/render-object (render-context db board-id)))]
      (-> (upd/update-object db object)
          (adopt-children object)
          (update-placeholder-object nil)))
    db))

(flow/reg-event ::add-placeholder-object add-placeholder-object)

;; Choosing another tool drops the placeholder.
(hooks/add-hook :board.tool.state/on-will-set-tool ::on-will-set-tool
                (fn [db & _] (update-placeholder-object db nil)))
