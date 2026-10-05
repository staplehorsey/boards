(ns board.selection.state
  "The selected objects of each viewport, and the drag-selection rect. Kept in
  the viewport data under ::root: {:selected-object-ids #{..}
  :multiselect-rect r :multiselect-origin p :multiselect-object-ids-before #{..}}.
  Original: board.selection.state (main.js:213306-213440, 445161-445510)."
  (:require [board.object.state.del :as del]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.group.object.state :as group-object]
            [board.input.state :as input]
            [board.viewport-data.state :as data]
            [geom.rect :as rect]
            [items.state]
            [red.hooks :as hooks]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn- update-root
  "Original: J_c."
  [db vk f & args]
  (data/update-viewport db vk (fn [d] (apply update d ::root f args))))

(flow/reg-sub ::root (fn [d _] (::root d)) (fn [vk] [:board.viewport-data.state/viewport-data vk]))
(flow/reg-sub ::selected-object-ids (fn [root _] (or (:selected-object-ids root) #{})) (fn [vk] [::root vk]))
(flow/reg-sub ::selected-object-count (fn [ids _] (count ids)) (fn [vk] [::selected-object-ids vk]))
(flow/reg-sub ::anything-selected? (fn [ids _] (boolean (seq ids))) (fn [vk] [::selected-object-ids vk]))
(flow/reg-sub ::selected-object-id? (fn [ids _ id] (contains? ids id)) (fn [vk _] [::selected-object-ids vk]))
(flow/reg-sub ::selected-only-object-id? (fn [ids _ id] (= ids #{id})) (fn [vk _] [::selected-object-ids vk]))

(flow/reg-sub ::selected-objects
              (fn [{:keys [ids objects items]} _]
                ;; The object as drawn (the render copy), or its stored item.
                ;; An undone creation stays selected (see board.undo.state/undo)
                ;; but is not drawn.
                (into [] (comp (keep #(or (get objects %) (get items %))) (remove :deleted)) ids))
              (fn [{:keys [file-id] :as vk}]
                {:ids [::selected-object-ids vk]
                 :objects [::transient/board-objects file-id]
                 :items [:items.state/parent-children file-id]}))
(flow/reg-sub ::single-selected-object
              (fn [objects _] (when (= 1 (count objects)) (first objects)))
              (fn [vk] [::selected-objects vk]))
(flow/reg-sub ::single-selected-object-id
              (fn [ids _] (when (= 1 (count ids)) (first ids)))
              (fn [vk] [::selected-object-ids vk]))
(flow/reg-sub ::selected-objects-bounds
              (fn [objects _] (rect/bounding-rect (map #(get-in % [:data :rect]) objects)))
              (fn [vk] [::selected-objects vk]))

(defn selected-object-ids [db vk] (flow/sub db ::selected-object-ids vk))

(defn set-selected-object-ids
  "Original: dN."
  [db vk ids & _]
  (let [ids (set ids)
        before (selected-object-ids db vk)]
    (if (= ids before)
      db
      (-> (update-root db vk #(-> % (assoc :selected-object-ids ids) (dissoc :selected-anchor)))
          (hooks/apply-hooks ::on-selection-changed-hook vk ids before)))))

(flow/reg-event ::set-selected-object-ids set-selected-object-ids)

(defn unselect-objects
  "Original: eN."
  [db vk]
  (set-selected-object-ids db vk #{}))

(flow/reg-event ::unselect-objects unselect-objects)

(defn unselect-object-ids
  "Original: V_c."
  [db vk ids]
  (set-selected-object-ids db vk (reduce disj (selected-object-ids db vk) ids)))

(flow/reg-event ::unselect-object-ids unselect-object-ids)

(defn- indirect
  "What a click on `object` selects: the outermost group it is in, or within
  the entered group, the outermost group below it (or the object). Original:
  t0c.
  TODO(port): :enter-group?."
  [db {:keys [file-id] :as vk} object]
  (let [items (get-in db [:items file-id :woc :items])
        k (group-object/group-ids items object)
        g (group-object/active-group-id db vk)
        below (when g (take-while #(not= % g) k))]
    (cond
      (empty? k) object
      (and g (< (count below) (count k))) (if-let [id (last below)] (get items id) object)
      :else (get items (last k)))))

(defn select-object
  "Selects `object` (with :direct? false, what a click on it selects); with
  :multiselect? toggles it in the selection. The entered group becomes the
  selected object's nearest group. Editing another object's text ends.
  Original: fN."
  [db vk object & {:keys [multiselect? direct?] :or {direct? true}}]
  (let [object (if (or direct? (nil? object)) object (indirect db vk object))]
    (if-let [id (:item-id object)]
      (let [before (selected-object-ids db vk)
            ids (if (and multiselect? (not= before #{id}))
                  (if (contains? before id) (disj before id) (conj before id))
                  #{id})
            db (if (or (flow/sub db :board.input.state/is-input-object-id? id vk)
                       (flow/sub db :board.input.state/will-set-input-object-id? id vk))
                 db
                 (input/unset-input-object-id db))]
        (-> (set-selected-object-ids db vk ids)
            (update-root vk dissoc :selected-anchor)
            (group-object/set-active-group-id
             vk (first (group-object/group-ids (get-in db [:items (:file-id vk) :woc :items]) object)))))
      (unselect-objects db vk))))

(flow/reg-event ::select-object select-object)

(defn select-active-group
  "Selects the entered group, leaving it. Original: v0c."
  [db vk]
  (if-let [id (group-object/active-group-id db vk)]
    (select-object db vk (get-in db [:items (:file-id vk) :woc :items id]) :direct? true)
    db))

(flow/reg-event ::select-active-group select-active-group)

(defn- selectable? [object]
  (and (= :object (:item-type object)) (not (:deleted object))
       (not (get-in object [:data :locked]))))

(defn select-all
  "Selects the board's top-level objects (children go with their parents).
  Original: w0c.
  TODO(port): the active group's objects while a group is entered."
  [db {:keys [file-id] :as vk}]
  (let [objects (get-in db [::transient/objects file-id])
        child? #(when-let [p (get objects (get-in % [:data :parent-object-id]))] (not (:deleted p)))]
    (set-selected-object-ids db vk (for [[id o] objects :when (and (selectable? o) (not (child? o)))] id))))

(flow/reg-event ::select-all select-all)

;; ---------------------------------------------------------------------------
;; Drag selection

(flow/reg-sub ::selection-rect (fn [root _] (:multiselect-rect root)) (fn [vk] [::root vk]))
(flow/reg-sub ::selection-rect-active? (fn [r _] (some? r)) (fn [vk] [::selection-rect vk]))
(flow/reg-sub ::multiselect-ids-before (fn [root _] (:multiselect-object-ids-before root)) (fn [vk] [::root vk]))
(flow/reg-sub ::multiselect-origin (fn [root _] (:multiselect-origin root)) (fn [vk] [::root vk]))

(defn start-selection-rect [db vk origin baseline]
  (update-root db vk assoc :multiselect-origin origin :multiselect-object-ids-before (set baseline)))

(defn- objects-in-rect
  "The objects the drag rect fully contains.
  TODO(port): the original filters with the spatial index (BK), the active
  group (f0c), children of selected frames (h0c-l0c) and locks (e0c)."
  [db file-id r]
  (for [[id o] (get-in db [::transient/objects file-id])
        :let [or (get-in o [:data :rect])]
        :when (and (selectable? o) (rect/rect? or) (rect/contains-rect? or r)
                   (nil? (get-in o [:data :parent-object-id])))]
    id))

(defn set-selection-rect
  "Original: HOf."
  [db vk r & {:keys [xor?]}]
  (let [db (assoc db ::selecting? true)
        db (update-root db vk assoc :multiselect-rect r)
        db (if (and xor? (nil? (flow/sub db ::multiselect-ids-before vk)))
             (update-root db vk assoc :multiselect-object-ids-before (selected-object-ids db vk))
             db)
        ids (set (objects-in-rect db (:file-id vk) r))]
    (if xor?
      (let [before (or (flow/sub db ::multiselect-ids-before vk) #{})]
        (set-selected-object-ids db vk (into (reduce disj before ids) (remove before ids))))
      (set-selected-object-ids db vk ids))))

(flow/reg-event ::set-selection-rect set-selection-rect)

(defn clear-selection-rect
  "Original: n0c."
  [db vk]
  (-> (dissoc db ::selecting?)
      (update-root vk dissoc :multiselect-rect :multiselect-origin :multiselect-object-ids-before)))

(flow/reg-event ::clear-selection-rect clear-selection-rect)

(defn unselect-ids-in-all-viewports
  "Original: W_c."
  [db board-id ids]
  (reduce (fn [db viewport-id]
            (unselect-object-ids db {:file-id board-id :viewport-id viewport-id} ids))
          db (keys (get-in db [:items board-id :woc :viewports]))))

;; A deleted object leaves the selection. Original: GQm.
(hooks/add-hook :board.object.state.del/on-object-deleted ::on-object-deleted
                (fn [db object & _] (unselect-ids-in-all-viewports db (:parent-id object) [(:item-id object)])))

(defmulti auto-delete-children?
  "Whether an object's children go when it does. Original:
  board.group.model/auto-delete-children? (J0c)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod auto-delete-children? :default [_] false)
(doseq [t [:group :mindmap :stack]] (defmethod auto-delete-children? t [_] true))

(defn- with-nested
  "`ids` and the objects nested in them, down to (and including) children
  that go with their parent. Original: K0c (Cxb)."
  [db board-id ids]
  (let [items (get-in db [:items board-id :woc :items])
        children (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals items)))]
    (loop [todo (vec ids) out #{}]
      (if-let [id (peek todo)]
        (if (contains? out id)
          (recur (pop todo) out)
          (let [{auto true others false} (group-by (comp boolean auto-delete-children?) (children id))]
            (recur (into (pop todo) (map :item-id others)) (into (conj out id) (map :item-id auto)))))
        out))))

(defn delete-selected-objects
  "Deletes the selected objects. What they hold is selected first, so the
  children that outlive them (moving up to the parent) stay selected.
  Original: vGg."
  [db vk & {:keys [cascade-delete-children?]}]
  (let [ids (selected-object-ids db vk)
        objects (keep #(get-in db [:items (:file-id vk) :woc :items %]) ids)]
    (-> (set-selected-object-ids db vk (if (seq ids) (with-nested db (:file-id vk) ids) #{}))
        (del/delete-objects objects :cascade-delete-children? cascade-delete-children?))))

(flow/reg-event ::delete-selected-objects delete-selected-objects)

(defn select-connector-anchor
  "Selects `anchor` ({:segment …}) of connector `object`, selecting the
  connector too. Original: q0c."
  [db vk object anchor & _]
  (-> (set-selected-object-ids db vk #{(:item-id object)})
      (update-root vk assoc :selected-anchor anchor)))

(flow/reg-event ::select-connector-anchor select-connector-anchor)
(flow/reg-event ::unselect-connector-anchor
                ;; Original: r0c.
                (fn [db vk] (update-root db vk dissoc :selected-anchor)))
(flow/reg-sub ::selected-connector-anchor (fn [root _] (:selected-anchor root)) (fn [vk] [::root vk]))

(defn reorder-selected-objects
  "Original: gN."
  [db vk direction]
  (let [index (get-in db [:items (:file-id vk) :woc :object-index])
        ids (selected-object-ids db vk)
        ordered (filter ids (when index (vindex/ordered-ids index)))
        ;; Topmost first when raising (so a run brought to the front comes
        ;; out reversed, as in the original).
        ordered (if (#{:top :up} direction) (reverse ordered) ordered)]
    (reduce #(upd/reorder-object %1 %2 direction) db ordered)))

(flow/reg-event ::reorder-selected-objects reorder-selected-objects)
