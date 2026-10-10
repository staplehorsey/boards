(ns board.selection.state
  "The selected objects of each viewport, and the drag-selection rect. Kept in
  the viewport data under ::root: {:selected-object-ids #{..}
  :multiselect-rect r :multiselect-origin p :multiselect-object-ids-before #{..}}.
  Original: board.selection.state (main.js:213306-213440, 445161-445510)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.object.state.del :as del]
            [board.object.state.moving]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.group.object.state :as group-object]
            [board.group.state :as group]
            [board.input.state :as input]
            [board.viewport-data.state :as data]
            [geom.paper :as paper]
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

(flow/reg-sub ::hover-selected-object-ids
              ;; The selected objects the filter menu's hovered kind picks out.
              ;; Original: y0c.
              (fn [root _] (:hover-selected-object-ids root)) (fn [vk] [::root vk]))
(flow/reg-event ::set-hover-selected-object-ids
                ;; Original: z0c.
                (fn [db vk ids] (update-root db vk assoc :hover-selected-object-ids (set ids))))
(flow/reg-event ::clear-hover-selected-object-ids
                ;; Original: A0c.
                (fn [db vk] (update-root db vk dissoc :hover-selected-object-ids)))

(flow/reg-sub ::selected-objects
              (fn [{:keys [ids objects items moving]} _]
                ;; The object as drawn (the render copy), or its stored item.
                ;; An undone creation stays selected (see board.undo.state/undo)
                ;; but is not drawn.
                ;; Objects this client is moving are their stored items until the drop,
                ;; as the original's selected objects (bN, the stored items) are: the
                ;; selection's views and commands don't run again on every pointer move.
                (into [] (comp (keep #(or (when-not (contains? moving %) (get objects %)) (get items %)))
                               (remove :deleted))
                      ids))
              (fn [{:keys [file-id] :as vk}]
                {:ids [::selected-object-ids vk]
                 :objects [::transient/board-objects file-id]
                 :items [:items.state/parent-children file-id]
                 :moving [:board.object.state.moving/all-moving-object-ids]}))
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
  "Unselects everything, which ends the editing of an object's text (an undo
  taking back the object being edited leaves no edit behind). Original: eN
  (AM, then dN with nothing, then r0c)."
  [db vk]
  (-> (input/unset-input-object-id db)
      (set-selected-object-ids vk #{})
      (cond-> vk (update-root vk dissoc :selected-anchor))))

(flow/reg-event ::unselect-objects unselect-objects)

(defn unselect-object-ids
  "Original: V_c."
  [db vk ids]
  (set-selected-object-ids db vk (reduce disj (selected-object-ids db vk) ids)))

(flow/reg-event ::unselect-object-ids unselect-object-ids)

(defn- indirect
  "What a click on `object` selects: the outermost group it is in, or within
  the entered group, the outermost group below it (or the object). With
  `enter-group?` (a double click), one group further in. Original: t0c."
  [db {:keys [file-id] :as vk} object enter-group?]
  (let [items (get-in db [:items file-id :woc :items])
        k (group-object/group-ids items object)
        g (group-object/active-group-id db vk)
        below (when g (take-while #(not= % g) k))]
    (cond
      (empty? k) object
      enter-group? (if-let [id (last (butlast (if g below k)))] (get items id) object)
      (and g (< (count below) (count k))) (if-let [id (last below)] (get items id) object)
      :else (get items (last k)))))

(defn select-object
  "Selects `object` (with :direct? false, what a click on it selects); with
  :multiselect? toggles it in the selection. The entered group becomes the
  selected object's nearest group. Editing another object's text ends.
  Original: fN. The original also reads :keep-route? (never used) and
  clears a :playing-object-id at the db root (Y_c); nothing sets that key
  there (the playing link lives under board.link.state/root), so it has no
  effect and is not reproduced."
  [db vk object & {:keys [multiselect? direct? enter-group?] :or {direct? true}}]
  (let [object (if (or direct? (nil? object)) object (indirect db vk object enter-group?))]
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

(defmulti deselect-children-on-drag?
  "Whether a drag selection that takes this object leaves its children out.
  Original: board.group.model/deselect-children-on-drag? (k0c)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod deselect-children-on-drag? :default [_] false)
(doseq [t [:frame :group :mindmap :stack]]
  (defmethod deselect-children-on-drag? t [_] true))

(defn select-all
  "Selects the board's objects (within the entered group), leaving out the
  children of frames, groups, mind maps and stacks and locked objects;
  when those are already selected, the locked ones too. Original: w0c
  (with f0c and l0c)."
  [db {:keys [file-id] :as vk}]
  (let [items (get-in db [:items file-id :woc :items])
        objects (get-in db [::transient/objects file-id])
        g (group-object/active-group-id db vk)
        all (filter #(and (= :object (:item-type %)) (not (:deleted %))
                          (or (nil? g) (some #{g} (group-object/group-ids items %))))
                    (vals objects))
        holders (set (map :item-id (filter deselect-children-on-drag? all)))
        all (remove (fn [o] (some #(holders (:item-id %))
                                  (->> (iterate #(get items (get-in % [:data :parent-object-id])) o)
                                       rest (take-while some?))))
                    all)
        unlocked (set (map :item-id (remove #(get-in % [:data :locked]) all)))
        ids (if (= unlocked (selected-object-ids db vk)) (set (map :item-id all)) unlocked)]
    (-> (set-selected-object-ids db vk ids)
        (update-root vk dissoc :selected-anchor))))

(flow/reg-event ::select-all select-all)

;; ---------------------------------------------------------------------------
;; Drag selection

(flow/reg-sub ::selection-rect (fn [root _] (:multiselect-rect root)) (fn [vk] [::root vk]))
(flow/reg-sub ::selection-rect-active? (fn [r _] (some? r)) (fn [vk] [::selection-rect vk]))
(flow/reg-sub ::multiselect-ids-before (fn [root _] (:multiselect-object-ids-before root)) (fn [vk] [::root vk]))
(flow/reg-sub ::multiselect-origin (fn [root _] (:multiselect-origin root)) (fn [vk] [::root vk]))

(defn start-selection-rect [db vk origin baseline]
  (update-root db vk assoc :multiselect-origin origin :multiselect-object-ids-before (set baseline)))

(defn- group-object? [o] (= :group (get-in o [:data :object-type])))

(defn- outline
  "The path an object is hit by, as a unipath: its :cont-path (connectors),
  :collision-path, :outline-path, :outline-rect, :path, or its rect.
  Original: CDc with ADc and yDc."
  [o]
  (let [{:keys [cont-path collision-path outline-path outline-rect path rect]} (:data o)
        p (or cont-path collision-path outline-path)
        p (if (or p (not outline-rect)) (or p path) nil)]
    (cond
      (paper/path? p) (unipath/fromPaperJSON (js/JSON.parse (paper/->json p)))
      (rect/rect? (or outline-rect rect)) (unipath/Unipath.rectangle (clj->js (select-keys (or outline-rect rect) [:x :y :width :height]))))))

(defn- touches?
  "Whether the drag rect `r` selects object `o`: its outline crosses the
  rect's edges or lies inside it; a group always. Original: BK."
  [o r]
  (or (= :group (get-in o [:data :object-type]))
      (when-let [^js u (outline o)]
        (let [b (.-bounds u)]
          (or (and (<= (:x r) (.-x b)) (<= (:y r) (.-y b))
                   (<= (+ (.-x b) (.-width b)) (+ (:x r) (:width r)))
                   (<= (+ (.-y b) (.-height b)) (+ (:y r) (:height r))))
              (pos? (.-length (.getIntersections u (unipath/Unipath.rectangle (clj->js (select-keys r [:x :y :width :height])))))))))))

(defn- path-touches?
  "Whether the outline `u` crosses the lasso `path`, or the closed path holds
  the first point of one of its subpaths. Original: qrb (Kqb, Pqb)."
  [^js u ^js path]
  (boolean
   (or (pos? (.-length (.getIntersections u path)))
       (and (.-closed path)
            (some (fn [^js sub] (when-let [^js s (.-firstSegment sub)] (.contains path (.-point s))))
                  (.subpaths u))))))

(defn- clipped-rect
  "The part of rect `a` within rect `b`, or nil without area. Original: SYa
  with sYa."
  [a b]
  (let [x (max (rect/left a) (rect/left b)) y (max (rect/top a) (rect/top b))
        w (- (min (rect/right a) (rect/right b)) x) h (- (min (rect/bottom a) (rect/bottom b)) y)]
    (when (and (pos? w) (pos? h)) {:x x :y y :width w :height h})))

(defn- objects-in-rect
  "The objects the drag rect selects: those it touches (an object with
  children only when wholly inside), within the entered group; a group only
  when it touches one of the group's children, and then not those children;
  not the children of a selected frame, group, mind map or stack; nothing
  locked. With a lasso `path` they are those the path touches, or holds, and
  `filter-f` keeps some of them. Original: HOf's chain BK, f0c, h0c, i0c,
  j0c, l0c, e0c, and WPg with CHc and g0c's :path."
  [db {:keys [file-id] :as vk} r & {:keys [path filter-f]}]
  (let [items (get-in db [:items file-id :woc :items])
        objects (get-in db [::transient/objects file-id])
        parent-of #(get-in % [:data :parent-object-id])
        ancestors (fn [o] (->> (iterate #(get items (parent-of %)) o) rest (take-while some?)))
        has-children (set (keep #(when-not (:deleted %) (parent-of %)) (vals items)))
        touched (for [[_ o] objects
                      :let [or (get-in o [:data :rect])]
                      :when (and (= :object (:item-type o)) (not (:deleted o)) (rect/rect? or)
                                 (rect/intersects? or r)
                                 (if path
                                   (when-let [u (outline o)] (path-touches? u path))
                                   (touches? o r))
                                 ;; Only where it shows (g0c).
                                 (if-let [c (group/object-clip-rect items o)]
                                   (if path
                                     (when-let [visible (clipped-rect or c)]
                                       (path-touches? (unipath/Unipath.rectangle (clj->js visible)) path))
                                     (rect/intersects? c r))
                                   true))]
                  o)
        g (group-object/active-group-id db vk)
        touched (if g (filter #(some #{g} (group-object/group-ids items %)) touched) touched)
        non-group-ids (set (map :item-id (remove group-object? touched)))
        touched (remove #(and (group-object? %)
                              (not-any? (fn [c] (= (:item-id %) (parent-of (get items c)))) non-group-ids))
                        touched)
        group-ids (set (map :item-id (filter group-object? touched)))
        touched (remove #(some group-ids (group-object/group-ids items %)) touched)
        touched (remove #(and (has-children (:item-id %)) (not (group-object? %))
                              (not (rect/contains-rect? (get-in % [:data :rect]) r)))
                        touched)
        holders (set (map :item-id (filter deselect-children-on-drag? touched)))
        touched (remove #(some (comp holders :item-id) (ancestors %)) touched)]
    (map :item-id (cond->> (remove #(get-in % [:data :locked]) touched) filter-f (filter filter-f)))))

(defn set-selection-rect
  "Original: HOf."
  [db vk r & {:keys [xor?]}]
  (let [db (assoc db ::selecting? true)
        db (update-root db vk assoc :multiselect-rect r)
        db (if (and xor? (nil? (flow/sub db ::multiselect-ids-before vk)))
             (update-root db vk assoc :multiselect-object-ids-before (selected-object-ids db vk))
             db)
        ids (set (objects-in-rect db vk r))]
    (if xor?
      (let [before (or (flow/sub db ::multiselect-ids-before vk) #{})]
        (set-selected-object-ids db vk (into (reduce disj before ids) (remove before ids))))
      (set-selected-object-ids db vk ids))))

(flow/reg-event ::set-selection-rect set-selection-rect)

(defn select-objects-in-path
  "Selects the objects a lasso path touches or holds (those `filter-f`
  accepts). Original: WPg (select-objects-in-path)."
  [db vk ^js path & {:keys [filter-f]}]
  (let [b (.-bounds path)
        r {:x (.-x b) :y (.-y b) :width (.-width b) :height (.-height b)}]
    (set-selected-object-ids db vk (set (objects-in-rect db vk r :path path :filter-f filter-f)))))

(flow/reg-event ::select-objects-in-path select-objects-in-path)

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

;; Objects a menu points at (the filter selection menu's rows), shown as
;; selected while hovered. Original: y0c, z0c, A0c.
(flow/reg-sub ::hover-selected-object-ids :hover-selected-object-ids (fn [vk] [::root vk]))
(flow/reg-event ::set-hover-selected-object-ids
                (fn [db vk ids] (update-root db vk assoc :hover-selected-object-ids (set ids))))
(flow/reg-event ::clear-hover-selected-object-ids
                (fn [db vk] (update-root db vk dissoc :hover-selected-object-ids)))

(flow/reg-sub ::selected-objects-with-children
              ;; The selected objects and everything nested in them. Original: P_c.
              (fn [{:keys [items ids]} _vk]
                (let [children (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals items)))]
                  (loop [todo (vec ids) seen #{} out []]
                    (if-let [id (peek todo)]
                      (if (seen id)
                        (recur (pop todo) seen out)
                        (recur (into (pop todo) (map :item-id (children id))) (conj seen id)
                               (cond-> out (get items id) (conj (get items id)))))
                      out))))
              (fn [{:keys [file-id] :as vk}] {:items [:items.state/parent-children file-id] :ids [::selected-object-ids vk]}))
