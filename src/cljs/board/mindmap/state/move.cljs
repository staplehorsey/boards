(ns board.mindmap.state.move
  "Dragging mind map nodes: while a node moves with the pointer, it and its
  subtree stay put and a placeholder of the node follows the pointer, styled
  as it would be where it would drop; on release the node moves under the
  node it was dropped beside (as a child, or a sibling before or after it),
  into the object it was dropped in, or off on its own as a new map.
  Original: board.mindmap.state.move (the :mindmap methods of the moving
  system: on-movement-started OXc, get-object-delta rYc, on-movement-updated
  TXc, move-object E4c, did-move-object QQm; and z_g, r_g, w_g, B_g, A_g;
  main.js:313220-313430, 491630-491690)."
  (:require [board.group.state :as group]
            [board.guides.state.toggle]
            [board.mindmap.layout :as layout]
            [board.mindmap.state :as mindmap]
            [board.object.model.move :as move-model]
            [board.object.render :as render]
            [board.object.state.move :as move]
            [board.multiplayer.moves]
            [board.object.state.moving :as moving]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [geom.rect :as rect]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn- mindmap? [o] (= :mindmap (get-in o [:data :object-type])))
(defn- parent-id [o] (get-in o [:data :parent-object-id]))
(defn- level [o] (get-in o [:data :level] 0))
(defn- items [db board-id] (get-in db [:items board-id :woc :items]))

(defn- root?
  "Original: HJ."
  [o]
  (or (get-in o [:data :is-root?]) (nil? (parent-id o))))

(defn- style-of
  "A style attribute, the node's own or inherited. Original: iFc."
  [o k]
  (let [v (get-in o [:data :style k])]
    (if (some? v) v (get-in o [:data :inherited-style k]))))

(defn- merge-styles
  "Maps merged, nil values left out. Original: pFc."
  [ms]
  (into {} (comp cat (remove (comp nil? val))) ms))

(defn- passed-style
  "Original: qFc."
  [o]
  (merge-styles [(get-in o [:data :inherited-style]) (get-in o [:data :style])]))

(defn- descendant-of?
  "Whether `o` lies (at any depth) under object `id`. Original: TDc."
  [all o id]
  (loop [p (parent-id o) seen #{}]
    (cond (nil? p) false
          (= p id) true
          (seen p) false
          :else (recur (parent-id (get all p)) (conj seen p)))))

(defn- map-root
  "The root of the map `o` is in. Original: u_g."
  [all o]
  (loop [o o seen #{}]
    (cond (nil? o) nil
          (root? o) o
          (or (seen (:item-id o)) (not (mindmap? o))) nil
          :else (recur (get all (parent-id o)) (conj seen (:item-id o))))))

(defn- subtree-ids
  "`o`'s id and its descendants'. Original: concat-object-children-ids (XDc)."
  [db o]
  (into #{(:item-id o)} (move/descendant-ids db (:parent-id o) [(:item-id o)])))

(defn- direct-drag? [m o]
  (and (:with-pointer? m) (contains? (:direct-ids m) (:item-id o))))

;; ---------------------------------------------------------------------------
;; Where a node would drop. Original: r_g, t_g, w_g, x_g, z_g.

(defn- cx [{:keys [x width]}] (+ x (/ width 2)))
(defn- cy [{:keys [y height]}] (+ y (/ height 2)))
(defn- left [r] (:x r))
(defn- right [r] (+ (:x r) (:width r)))

(defn- transpose
  "Original: n_g."
  [{:keys [x y width height]}]
  {:x y :y x :width height :height width})

(defn- turn-side
  "Original: o_g."
  [side]
  (case side :top :left :bottom :right :left :top :right :bottom side))

(defn- side-edge
  "Original: m_g."
  [r side]
  (case side :top (:y r) :bottom (+ (:y r) (:height r)) :left (left r) :right (right r)))

(defn- opposite [side] (case side :top :bottom :bottom :top :left :right :right :left))

(defn- outside-by
  "How far `v` lies outside `r` vertically (negative inside). Original: jZa."
  [v r]
  (- (js/Math.abs (- v (cy r))) (/ (:height r) 2)))

(defn- relation
  "How the node at `b` would go with node `c`: as a child of the root, as a
  child, or as a sibling, with the side, the place (:before or :after) and
  the distance. Original: r_g."
  [all b c]
  (let [d (or (get-in c [:data :container-rect]) (get-in c [:data :rect]))
        g (get-in c [:data :rect])
        k (or (style-of c :side) :right)
        root? (root? c)
        q (or (style-of c :collapsed?)
              (not (some #(and (= (:item-id c) (parent-id %)) (not (:deleted %))) (vals all))))
        r (if root? (= :vertical (style-of c :layout)) (contains? #{:bottom :top} k))
        [t v y B] (if r (conj (mapv transpose [b d g]) (turn-side k)) [b d g k])
        C (cy t)]
    (if root?
      (let [F (- (cx t) (cx y))
            m (- C (cy v))]
        (when (and (< (js/Math.abs F) (+ 192 (/ (+ (:width t) (:width y)) 2)))
                   (< (js/Math.abs m) (+ 96 (/ (+ (:height t) (:height v)) 2))))
          {:type :root-child
           :side (let [s (if (< F 0) :left :right)] (if r (turn-side s) s))
           :pos (if (< m 0) :before :after)
           :distance (js/Math.abs F)}))
      (cond
        (and q (<= (outside-by C v) 0)
             (case B
               :right (< 0 (- (left t) (right y)) 192)
               :left (< 0 (- (left y) (right t)) 192)))
        {:type :child :distance (js/Math.abs (- (side-edge t (opposite B)) (side-edge y B)))
         :pos (if (< C (cy y)) :before :after)}

        (and (case B
               :right (and (< (- (left y) 96) (left t)) (< (left t) (right y)))
               :left (and (< (left y) (right t)) (< (right t) (+ (right y) 96))))
             (<= (outside-by C (-> v (update :y - 96) (update :height + 192))) 0))
        {:type :sibling :pos (if (< C (cy v)) :before :after) :distance (outside-by C y)}

        :else nil))))

(defn- rank
  "Original: t_g."
  [{:keys [same-root? type distance]}]
  [(if same-root? 0 1) (case type :child 0 :sibling 1 :root-child 2 :non-mindmap-parent 3) distance])

(defn- next-in-parent
  "The object after `o` in the board's order with the same parent.
  Original: sEc."
  [all index o]
  (let [c (parent-id o)]
    (loop [k (vindex/key-of index (:item-id o))]
      (when-let [k (when k (vindex/key-after index k))]
        (when-let [n (get all (vindex/id-at index k))]
          (if (= (parent-id n) c) n (recur k)))))))

(defn- key-after-id
  "Original: xOb."
  [index id]
  (if-let [k (vindex/key-of index id)] (vindex/key-after-key index k) (vindex/key-at-end index)))

(defn- key-before-id
  "Original: yOb."
  [index id]
  (if-let [k (vindex/key-of index id)] (vindex/key-before-key index k) (vindex/key-at-start index)))

(defn- target
  "The drop target, with the order the node would take. Original: w_g."
  [all index {:keys [item-id object type pos side]}]
  (when item-id
    (case type
      :non-mindmap-parent {:item-id item-id :type :non-mindmap-parent}
      (:child :root-child) {:item-id item-id
                            :order (if (= :before pos)
                                     (key-after-id index (:item-id object))
                                     (if-let [n (next-in-parent all index object)]
                                       (key-before-id index (:item-id n))
                                       (vindex/key-at-end index)))
                            :side side :type :mindmap}
      :sibling {:item-id (parent-id object)
                :order (if (= :before pos) (key-before-id index item-id) (key-after-id index item-id))
                :side side :type :mindmap})))

(defn- eligible-child?
  "Original: eligible-child? (oEc)."
  [node candidate]
  (or (not= (get-in node [:data :rect]) (get-in candidate [:data :rect]))
      (= :frame (get-in candidate [:data :object-type]))))

(defn- contains-point? [{:keys [x y width height]} p]
  (and (<= x (:x p) (+ x width)) (<= y (:y p) (+ y height))))

(defn drop-target
  "Where node `b` (moved with move `m`) would drop: the nearest fitting
  mind map node in the area around it (above the first other object under
  the pointer), or that object. Original: z_g with x_g."
  [db b {:keys [start-pos delta all-ids]}]
  (let [board-id (:parent-id b)
        all (items db board-id)
        index (get-in db [:items board-id :woc :object-index])
        m (get-in b [:data :rect])
        q (:item-id (map-root all b))
        r (-> m (update :x - 96) (update :y - 96) (update :width + 192) (update :height + 192))
        pointer (merge-with + start-pos delta)
        others (disj (set all-ids) (:item-id b))
        candidates (->> (vals all)
                        (filter (fn [t]
                                  (let [tr (get-in t [:data :rect])]
                                    (and (not (:deleted t)) (rect/rect? tr)
                                         (not (contains? others (:item-id t)))
                                         (<= (:x r) (right tr)) (<= (:x tr) (right r))
                                         (<= (:y r) (+ (:y tr) (:height tr))) (<= (:y tr) (+ (:y r) (:height r)))
                                         (not (descendant-of? all t (:item-id b)))
                                         (or (mindmap? t)
                                             (and (eligible-child? b t) (contains-point? tr pointer)))))))
                        (sort-by #(group/absolute-order all %) (comp - vindex/compare-keys)))
        ;; Down to the first object that isn't a node (y_g).
        candidates (let [[a b] (split-with mindmap? candidates)] (concat a (take 1 b)))]
    (->> candidates
         (keep (fn [t]
                 (if-not (mindmap? t)
                   {:type :non-mindmap-parent :item-id (:item-id t) :object t}
                   (when-let [{:keys [type side] :as v} (relation all m t)]
                     (when-not (and (#{:root-child :child} type) (= (:item-id t) (:item-id b)))
                       (assoc v :item-id (:item-id t) :object t
                              :same-root? (= q (:item-id (map-root all t)))
                              :side (or side (style-of t :side))))))))
         (sort-by rank)
         first
         (target all index))))

;; ---------------------------------------------------------------------------
;; The node as it would drop. Original: A_g, B_g.

(defn- refit
  "`node` at level `lvl`, its text kept where it was and its box grown
  around it by the level's padding. Original: due after aFc."
  [node lvl]
  (let [{:keys [x y]} (get-in node [:data :rect])
        old (render/mindmap-level-style (level node))
        new (render/mindmap-level-style lvl)]
    (-> node
        (assoc-in [:data :level] lvl)
        (update-in [:data :rect] assoc :x (- (+ x (:px old)) (:px new)) :y (- (+ y (:py old)) (:py new))))))

(defn- as-root
  "`node` as a map's root. Original: A_g."
  [node]
  (-> node
      (refit 0)
      (update :data dissoc :parent-object-id :connector-rect :container-rect)
      (assoc-in [:data :rgfx 1] nil)
      (assoc-in [:data :is-root?] true)
      (assoc-in [:data :inherited-style] (dissoc (passed-style node) :color :side :icon-deco))
      (update-in [:data :style] select-keys [:icon-deco])))

(defn dropped
  "`node` placed at drop target `b` (nil: on its own). Original: B_g."
  [db node b]
  (let [all (items db (:parent-id node))
        d (get all (:item-id b))
        g (when d (assoc-in d [:data :inherited-style :side] (:side b)))]
    (cond
      (and g (mindmap? g))
      (let [k (:item-id b)
            lvl (inc (level g))
            index (get-in db [:items (:parent-id node) :woc :object-index])
            order (vindex/key-before-key index (:order b))
            q (dissoc (passed-style g) :collapsed?)
            q (if (and (not= (parent-id node) k) (root? g))
                (assoc q :color (mindmap/next-color (filter #(and (= k (parent-id %)) (not (:deleted %))) (vals all))))
                q)
            b (-> node
                  (assoc-in [:data :parent-object-id] k)
                  (assoc-in [:data :is-root?] false)
                  (update-in [:data :inherited-style]
                             (fn [c] (cond-> (merge-styles [c q]) (not (:collapsed? q)) (dissoc :collapsed?))))
                  (update-in [:data :style] dissoc :lines :layout)
                  (assoc-in [:data :order] order))]
        (if (not= lvl (level node)) (refit b lvl) b))

      g (assoc-in (as-root node) [:data :parent-object-id] (:item-id g))
      (parent-id node) (as-root node)
      :else node)))

;; ---------------------------------------------------------------------------
;; The moving system's methods for nodes.

(defn- translate
  "Original: gFc."
  [node delta]
  (cond-> (move-model/translate-object node delta)
    (get-in node [:data :container-rect])
    (update-in [:data :container-rect] #(-> % (update :x + (:x delta)) (update :y + (:y delta))))))

(defmethod moving/on-movement-started :mindmap [m o db]
  (if-not (direct-drag? m o)
    [m db]
    [(-> m
         (update ::dragged-ids (fnil conj #{}) (:item-id o))
         (assoc ::placeholder o ::render-context (placeholder/render-context db (:parent-id o)))
         (update ::hide-delta-ids (fnil into #{}) (subtree-ids db o)))
     db]))

(defmethod moving/object-delta :mindmap [o m]
  (when-not (contains? (::hide-delta-ids m) (:item-id o)) (:delta m)))

(flow/reg-sub ::fade?
              ;; The dragged node and the nodes under it draw faded where they
              ;; were. Original: l_g (with fRc .3 in U_g and .6 in iRf).
              ;; Also while someone else drags it (board.multiplayer.moves).
              (fn [db id]
                (or (contains? (::hide-delta-ids (moving/fast-move db)) id)
                    (boolean (some #(contains? (::hide-delta-ids (:m %)) id)
                                   (vals (:board.multiplayer.moves/moves db)))))))

(defmethod moving/movement-overlay :mindmap [o m db]
  ;; The dragged node draws as its placeholder above the board: a white card
  ;; with a faint line to the node it would drop under, and the count of the
  ;; nodes dragged when several are (UOf, i1g).
  (when (= (:item-id o) (:item-id (::placeholder m)))
    (let [ctx (::render-context m)
          p (render/render-object (::placeholder m) ctx)
          parent (get (items db (:parent-id p)) (parent-id p))
          branch (when (and parent (mindmap? parent) (not (:deleted parent)))
                   (layout/drag-branch (:theme ctx) p parent))]
      {:object p
       :node-count (count (::dragged-ids m))
       :line (:line branch)
       :line-rect (:connector-rect branch)})))

(defmethod moving/on-movement-updated :mindmap [m o db]
  (if-not (and (direct-drag? m o) (= (:item-id o) (:item-id (::placeholder m))))
    [m db]
    (let [n (count (::dragged-ids m))
          d (if (and (> n 1) (= n (count (:direct-ids m))))
              (let [p (merge-with + (:start-pos m) (:delta m)) r (get-in o [:data :rect])]
                {:x (- (:x p) (cx r)) :y (- (:y p) (cy r))})
              (:delta m))
          b (translate o d)
          t (when-not (flow/sub db :board.guides.state.toggle/no-snap?) (drop-target db b m))]
      [(-> m
           (cond-> (= :non-mindmap-parent (:type t)) (assoc :highlight-parent-ids #{(:item-id t)})
                   (not= :non-mindmap-parent (:type t)) (dissoc :highlight-parent-ids))
           (assoc ::drop-target t ::placeholder (dropped db b t)))
       db])))

(defmethod move/move-object :mindmap [db o delta m]
  ;; A dragged node stays (it drops in did-move-object); the nodes under it
  ;; move along (E4c).
  (if (direct-drag? m o)
    db
    ((get-method move/move-object :default) db o delta m)))

(defn- stale?
  "A drop onto nothing, the node itself or its subtree. Original: D_g."
  [db node t]
  (or (nil? t) (= (:item-id t) (:item-id node)) (descendant-of? (items db (:parent-id node)) t (:item-id node))))

(defmethod move/did-move-object :mindmap [db o m]
  (if-not (direct-drag? m o)
    db
    (let [{:keys [type] :as g} (::drop-target m)
          board-id (:parent-id o)
          old-parent (get (items db board-id) (parent-id o))
          target (when g (get (items db board-id) (:item-id g)))
          db (cond
               (and g (= :mindmap type))
               (if (stale? db o target)
                 db
                 (let [db (upd/update-object db (update-in target [:data :style] dissoc :collapsed?))]
                   (upd/update-object db (dropped db o g))))

               (and g (= :non-mindmap-parent type))
               (if (stale? db o target)
                 db
                 (upd/update-object db (dropped db (translate o (:delta m)) g)))

               :else (upd/update-object db (render/render-object (dropped db (translate o (:delta m)) nil)
                                                                  (placeholder/render-context db board-id))))]
      (if (and old-parent (mindmap? old-parent) (not (:deleted old-parent)))
        (layout/relayout db board-id old-parent)
        db))))
