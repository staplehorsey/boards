(ns board.mindmap.layout
  "Laying out a mind map: children stack beside their parent, centred on it,
  each subtree as tall as its container; each child draws the branch line
  from its parent. Runs whenever a node changes. Original: the horizontal
  layout of board.mindmap (Xue/IUc, main.js:240990-241130) and its lines
  and clip paths (dnf, cnf).
  The vertical layout turns it, fitted to the original's numbers (place-v,
  vertical-line).
  A collapsed node hides its subtree and shows how many nodes it holds in a
  badge beside it (Jnf; the badge from cnf).
  Angular (elbow) lines are fitted to the original's numbers on horizontal maps.
  Branches on a root's left side mirror those on its right.
  Vertical maps grow below the root and above it, mirrored.
  TODO(port): angular lines on vertical maps,
  the spread of lines from non-root parents with several children (only the
  root's is known), and dragging nodes."
  (:require [account.state.user]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [red.hooks :as hooks]
            [theme.model.token :as token]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(def ^:private gap "Between a node and its children." 96)
(def ^:private root-inset "How far inside the root its lines start." 40)

(defn- level [o] (get-in o [:data :level] 0))
(defn- rect [o] (get-in o [:data :rect]))
(defn- right [{:keys [x width]}] (+ x width))
(defn- cy [{:keys [y height]}] (+ y (/ height 2)))

(defn- vmargin "Space above and below a node in its container." [lvl]
  (case lvl 0 0 1 18 12))

(def ^:private badge-room "How far a collapsed node's badge reaches past it." 30)

(defn- collapsed? [o] (boolean (get-in o [:data :style :collapsed?])))

(defn- r5 [v] (/ (js/Math.round (* v 100000)) 100000))

(defn- mindmap-nodes [db board-id]
  (into {} (filter (fn [[_ o]] (and (= :mindmap (get-in o [:data :object-type])) (not (:deleted o)))))
        (get-in db [:items board-id :woc :items])))

(defn- children-index
  "Child ids by parent id, in order (the lowest order key first, on top)."
  [nodes]
  (update-vals (group-by #(get-in % [:data :parent-object-id]) (vals nodes))
               (fn [os] (mapv :item-id (sort-by #(get-in % [:data :order]) vindex/compare-keys os)))))

(defn root-of
  "The root node of the map `object` belongs to."
  [nodes object]
  (loop [o object seen #{}]
    (let [p (get nodes (get-in o [:data :parent-object-id]))]
      (if (and p (not (seen (:item-id p)))) (recur p (conj seen (:item-id o))) o))))

(defn- side-of [o]
  (or (get-in o [:data :style :side]) (get-in o [:data :inherited-style :side]) :right))

(defn- left? [o] (= :left (side-of o)))

(defn- by-side
  "`id`'s children by the side they grow on: a root's on both, other nodes'
  on their own."
  [nodes kids id]
  (let [o (get nodes id)]
    (if (zero? (level o))
      (group-by #(if (left? (get nodes %)) :left :right) (get kids id))
      {(if (left? o) :left :right) (get kids id)})))

(declare subtree-height)

(defn- column-height
  "How tall children `ks` of a node at level `lvl` stack."
  [nodes kids lvl ks]
  (if (seq ks)
    ;; Children keep the room their parent's margin leaves past theirs.
    (+ (reduce + 0 (map #(subtree-height nodes kids %) ks))
       (* 2 (max 0 (- (vmargin lvl) (vmargin (inc lvl))))))
    0))

(defn- subtree-height [nodes kids id]
  (let [o (get nodes id)
        lvl (level o)]
    (reduce max (+ (:height (rect o)) (* 2 (vmargin lvl)))
            (map #(column-height nodes kids lvl %) (vals (by-side nodes kids id))))))

(defn- place
  "Rects and containers for `id`'s subtree with the node at `x`, centred on
  `center-y`: {id {:rect :container-rect}}. Children on the left side stack
  right-aligned the same gap away."
  [nodes kids id x center-y]
  (let [o (get nodes id)
        {:keys [width height]} (rect o)
        r {:x x :y (- center-y (/ height 2)) :width width :height height}
        place-side (fn [side ks]
                     (let [hs (map #(subtree-height nodes kids %) ks)
                           total (reduce + 0 hs)]
                       (second
                        (reduce (fn [[top acc] [cid ch]]
                                  (let [cx (if (= :left side)
                                             (- x gap (:width (rect (get nodes cid))))
                                             (+ (right r) gap))]
                                    [(+ top ch) (merge acc (place nodes kids cid cx (+ top (/ ch 2))))]))
                                [(- center-y (/ total 2)) {}]
                                (map vector ks hs)))))
        placed (into {} (map (fn [[side ks]] (place-side side ks))) (by-side nodes kids id))
        own-h (subtree-height nodes kids id)
        badge (if (collapsed? o) badge-room 0)
        conts (map :container-rect (vals placed))
        from (reduce min (- x (if (left? o) badge 0)) (map :x conts))
        to (reduce max (+ (right r) (if (left? o) 0 badge)) (map right conts))]
    (assoc placed id {:rect r :container-rect {:x from :y (- center-y (/ own-h 2)) :width (- to from) :height own-h}})))

;; ---------------------------------------------------------------------------
;; The vertical layout: the horizontal one turned, children in a row below
;; their parent with their tops aligned. Fitted to the original's numbers:
;; rows start at the floor of their centred position, and a node sits at the
;; rounded centre of its container.

(defn- bottom [{:keys [y height]}] (+ y height))

(defn- top? [o] (= :top (side-of o)))

(defn- by-side-v
  "`id`'s children by the side they grow on: a root's above and below,
  other nodes' on their own."
  [nodes kids id]
  (let [o (get nodes id)]
    (if (zero? (level o))
      (group-by #(if (top? (get nodes %)) :top :bottom) (get kids id))
      {(if (top? o) :top :bottom) (get kids id)})))

(declare subtree-width)

(defn- row-width
  "How wide children `ks` of a node at level `lvl` line up."
  [nodes kids lvl ks]
  (if (seq ks)
    (+ (reduce + 0 (map #(subtree-width nodes kids %) ks))
       (* 2 (max 0 (- (vmargin lvl) (vmargin (inc lvl))))))
    0))

(defn- subtree-width [nodes kids id]
  (let [o (get nodes id)
        lvl (level o)]
    (reduce max (+ (:width (rect o)) (* 2 (vmargin lvl)))
            (map #(row-width nodes kids lvl %) (vals (by-side-v nodes kids id))))))

(defn- place-v
  "Rects and containers for `id`'s subtree, its node at `x`,`y` and its
  container starting at `cont-x` (nil for the root). Rows above a node
  line up on their bottoms."
  [nodes kids id x y cont-x]
  (let [o (get nodes id)
        {:keys [width height]} (rect o)
        r {:x x :y y :width width :height height}
        rows (for [[side ks] (by-side-v nodes kids id)]
               (let [ws (map #(subtree-width nodes kids %) ks)
                     total (reduce + 0 ws)
                     start (js/Math.floor (- (+ x (/ width 2)) (/ total 2)))]
                 {:start start
                  :end (+ start total)
                  :placed (second
                           (reduce (fn [[cx acc] [cid cw]]
                                     (let [{w :width h :height} (rect (get nodes cid))
                                           nx (js/Math.round (+ cx (/ (- cw w) 2)))
                                           ny (if (= :top side) (- y gap h) (+ y height gap))]
                                       [(+ cx cw) (merge acc (place-v nodes kids cid nx ny cx))]))
                                   [start {}]
                                   (map vector ks ws)))}))
        placed (apply merge {} (map :placed rows))
        own-w (subtree-width nodes kids id)
        cx0 (or cont-x (reduce min x (map :start rows)))
        cw (if cont-x own-w (- (reduce max (+ x width) (map :end rows)) cx0))
        badge (if (collapsed? o) badge-room 0)
        conts (map :container-rect (vals placed))
        from (reduce min (- y (if (top? o) badge 0)) (map :y conts))
        to (reduce max (+ (bottom r) (if (top? o) 0 badge)) (map bottom conts))]
    (assoc placed id {:rect r :container-rect {:x cx0 :y from :width cw :height (- to from)}})))

(defn- rounded-rect-d
  "The path of `rect` with its corners rounded by `r`, as the original builds
  it (QZc / DZc): each corner cut back along its edges with cos and sin, so
  its floats come out the same."
  [{:keys [x y width height]} r]
  (let [pts (cycle [[x y] [(+ x width) y] [(+ x width) (+ y height)] [x (+ y height)]])
        pt (fn [[px py]] (str px " " py " "))
        ;; Original: HZa (q moved by d along the direction from o to q).
        along (fn [[qx qy] [ox oy] d]
                (let [a (js/Math.atan2 (- qy oy) (- qx ox))]
                  [(+ qx (* d (js/Math.cos a))) (+ qy (* d (js/Math.sin a)))]))
        ;; Original: IZa.
        mid (fn [[ax ay] [bx by]] [(+ bx (* 0.5 (- ax bx))) (+ by (* 0.5 (- ay by)))])]
    (str (apply str (for [g (range 5)
                          :let [[m q k] (take 3 (drop g pts))
                                t (along q m (- r))
                                k' (along q k (- r))]]
                      (str (if (zero? g)
                             (str "M " (pt t))
                             (str "L " (pt t) "C " (pt (mid t q)) " " (pt (mid q k')) " " (pt k')))
                           "L " (pt k'))))
         "z")))

(defn- relative [r {:keys [x y]}] (-> r (update :x - x) (update :y - y)))

(defn- union [a b]
  (let [x (min (:x a) (:x b)) y (min (:y a) (:y b))]
    {:x x :y y :width (- (max (right a) (right b)) x)
     :height (- (max (+ (:y a) (:height a)) (+ (:y b) (:height b))) y)}))

(defn- vertical-line
  "The start, end and path data of a vertical map's branch from parent rect
  `pr` to child rect `cr`: from the root, from a point on its bottom (or top)
  edge 10px in, mapped from the child's place in the row (`span-w` wide) onto
  the middle half of the root; from other nodes, from the bottom (or top)
  centre. `s` is -1 for a branch growing upwards."
  [root? pr cr span-w s]
  (let [pc (js/Math.floor (+ (:x pr) (/ (:width pr) 2)))
        ex (js/Math.ceil (+ (:x cr) (/ (:width cr) 2)))
        ey (if (neg? s) (bottom cr) (:y cr))
        edge (if (neg? s) (:y pr) (bottom pr))
        ;; Relative to the child first, as the original's floats come out.
        lx' (+ (- pc (:x cr)) (if root? (* (/ (:width pr) 2) (/ (- ex pc) span-w)) 0))
        ex' (- ex (:x cr))
        ly' (- (if root? (- edge (* s 10)) edge) (:y cr))
        ey' (- ey (:y cr))
        dy' (- ey' ly')
        dx (r5 (- ex' lx')) dy (r5 dy')
        lx (r5 lx') ly (r5 ly')]
    {:conn {:x (min lx' ex') :y (min ly' ey') :width (js/Math.abs (- ex' lx')) :height (js/Math.abs dy')}
     :d (if root?
          (str "M" lx "," ly "c0," (* s 60) " " dx "," (r5 (- dy (* s 60))) " " dx "," dy)
          (str "M" lx "," ly "v" (* s 10) "c0," (* s 40) " " dx "," (r5 (- dy (* s 60))) " " dx ","
               (r5 (- dy (* s 20))) "v" (* s 10)))}))

(defn- branch-color [o]
  (or (get-in o [:data :style :color]) (get-in o [:data :inherited-style :color]) :default))

(defn- branch
  "The connector rect and line element of child `c` (rect `cr`) under parent
  rect `pr`; `span` is the root's container width (vertical) or height."
  [theme c cr parent pr vertical? span]
  (let [root? (zero? (level parent))
        ey (cy cr)
        ;; Lines from the root fan out: the child's place in the root's
        ;; column (`span` tall) maps onto the middle half of the root's
        ;; height, and they start a little further in the further they are
        ;; from the middle. Fitted to the original's numbers.
        ;; Angular lines all leave the root from its middle, further in the
        ;; further the child is from it.
        angular? (and (not vertical?)
                      (= :angular (or (get-in c [:data :style :lines]) (get-in c [:data :inherited-style :lines]))))
        ;; A branch on the left mirrors one on the right (`s` -1).
        s (if (and (not vertical?) (left? c)) -1 1)
        edge (if (neg? s) (:x pr) (right pr))
        spread (if (and root? (not angular?)) (* (/ (:height pr) 2) (/ (- ey (cy pr)) span)) 0)
        sx (cond
             (not root?) edge
             angular? (- edge (* s (+ 4 (* (js/Math.abs (- ey (cy pr))) (/ 17 60)))))
             :else (- edge (* s (+ root-inset (* (js/Math.abs spread) (/ 13 60))))))
        sy (+ (cy pr) spread)
        ex (if (neg? s) (right cr) (:x cr))
        dx (r5 (- ex sx)) dy (r5 (- ey sy))
        lx (r5 (- sx (:x cr))) ly (r5 (- sy (:y cr)))
        v (when vertical? (vertical-line root? pr cr span (if (top? c) -1 1)))
        color (branch-color c)
        tok (token/token-str :bg color)
        stroke (token/token->csscol :bg color theme :light)
        line {:d (cond
                   v (:d v)
                   (and angular? root?) (str "M" lx "," ly "v" dy "h" dx)
                   angular? (str "M" lx "," ly "h" (r5 (/ dx 2)) "v" dy "h" (r5 (/ dx 2)))
                   root? (str "M" lx "," ly "c" (* s 80) ",0 " (r5 (- dx (* s 80))) "," dy " " dx "," dy)
                   :else (str "M" lx "," ly "h" (* s 10) "c" (* s 40) ",0 " (r5 (- dx (* s 60))) "," dy " "
                              (r5 (- dx (* s 20))) "," dy "h" (* s 10)))
              :data-stroke tok :fill :none :stroke stroke :stroke-linecap :round :stroke-linejoin :round
              :stroke-width 4}
        conn (if v (:conn v) {:x (min lx (- ex (:x cr))) :y (min ly (r5 (- ey (:y cr))))
                              :width (js/Math.abs dx) :height (js/Math.abs dy)})]
    {:connector-rect conn
     :line (if root?
             (let [id (or (get-in c [:data :rgfx 1 1 1 1 :id]) (str "mm-clip-" (gensym)))
                   outer (relative (union pr cr) cr)
                   {:keys [x y width height]} outer]
               [:g
                [:defs [:clipPath {:fill-rule "evenodd" :id id}
                        [:path {:clip-rule "evenodd"
                                :d (str "M" x " " y " h" width " v" height " h" (- width) " z "
                                        (rounded-rect-d (relative pr cr) 6))}]]]
                [:path (assoc line :clip-path (str "url(#" id ")"))]])
             [:path line])}))

(defn- badge
  "The count of nodes under collapsed node `o` (rect `r`), on a line out of
  its far side. Original: the badge of cnf."
  [theme o {:keys [width height]} n vertical?]
  (let [color (branch-color o)
        tok (token/token-str :bg color)
        col (token/token->csscol :bg color theme :light)
        [lx ly] (cond (and vertical? (top? o)) [(/ width 2) 0] vertical? [(/ width 2) height]
                      (left? o) [0 (/ height 2)] :else [width (/ height 2)])
        [cx cy] (cond (and vertical? (top? o)) [lx (- ly 20)] vertical? [lx (+ ly 20)]
                      (left? o) [(- lx 20) ly] :else [(+ lx 20) ly])]
    [:g
     [:line {:data-stroke tok :fill :none :stroke col :stroke-linecap :round :stroke-linejoin :round
             :stroke-width 4 :x1 lx :x2 cx :y1 ly :y2 cy}]
     [:rect {:data-fill tok :fill col :height 20 :rx 10 :ry 10 :width 20 :x (- cx 10) :y (- cy 10)}]
     [:text {:class "always-visible" :data-fill (token/token-str :text-auto color)
             :fill (token/token->csscol :text-auto color theme :light)
             :font-family "Dinsical, system-ui, sans-serif" :font-size 13 :text-anchor :middle
             :x cx :y (+ cy 4)}
      [:tspan (str n)]]]))

(defn- subtree-ids
  "The ids under each of `ids` in `kids`."
  [kids ids]
  (loop [todo (vec (mapcat kids ids)) seen []]
    (if-let [id (peek todo)]
      (recur (into (pop todo) (get kids id)) (conj seen id))
      seen)))

(defn- render-ctx [db board-id]
  {:theme (flow/sub db :theme.state/theme board-id) :user-id (flow/sub db :account.state.user/user-id)})

(def ^:dynamic ^:private *laying-out* false)

(defn relayout
  "Lays out the map `object` belongs to, saving the nodes that change."
  [db board-id object]
  (binding [*laying-out* true]
    (let [nodes (mindmap-nodes db board-id)
          root (root-of nodes (get nodes (:item-id object) object))
          all-kids (children-index nodes)
          kids (into {} (remove (fn [[pid _]] (some-> (get nodes pid) collapsed?))) all-kids)
          r (rect root)]
      (if-not (and r (number? (:x r)) (contains? nodes (:item-id root)))
        db
        (let [vertical? (= :vertical (or (get-in root [:data :style :layout])
                                         (get-in root [:data :inherited-style :layout])))
              placed (if vertical?
                       (place-v nodes kids (:item-id root) (:x r) (:y r) nil)
                       (place nodes kids (:item-id root) (:x r) (cy r)))
              ;; The span a root's lines spread over: its children's column (or
              ;; row) on that side, or the root itself.
              spans (into {} (for [[side ks] (if vertical?
                                                (by-side-v nodes kids (:item-id root))
                                                (by-side nodes kids (:item-id root)))]
                               [side (max (if vertical? (:width r) (:height r))
                                          (if vertical? (row-width nodes kids 0 ks) (column-height nodes kids 0 ks)))]))
              span-of #(get spans (if vertical? (if (top? %) :top :bottom) (if (left? %) :left :right)))
              ctx (render-ctx db board-id)
              parent-of #(get nodes (get-in % [:data :parent-object-id]))]
          (reduce
           (fn [db [id {pr :rect cont :container-rect}]]
             (let [o (get nodes id)
                   moved (render/render-object (assoc-in o [:data :rect] pr) ctx)
                   laid (if-let [p (when (pos? (level o)) (parent-of o))]
                          (let [{:keys [connector-rect line]} (branch (:theme ctx) o pr p (get-in placed [(:item-id p) :rect]) vertical? (span-of o))]
                            (-> moved
                                (assoc-in [:data :connector-rect] connector-rect)
                                (assoc-in [:data :rgfx 1] line)))
                          moved)
                   n (when (collapsed? o) (count (subtree-ids all-kids [id])))
                   laid (cond-> (assoc-in laid [:data :container-rect] cont)
                          n (-> (assoc-in [:data :collapsed-count] n)
                                (assoc-in [:data :rgfx 2] (badge (:theme ctx) o pr n vertical?)))
                          (not n) (update :data dissoc :collapsed-count)
                          (and (not n) (pos? (level o))) (assoc-in [:data :rgfx 2] nil))]
               (if (= laid o) db (upd/update-object db laid))))
           ;; The nodes inside collapsed ones aren't drawn or laid out.
           (reduce (fn [db id]
                     (let [o (get nodes id)
                           o' (update o :data dissoc :rect :connector-rect :container-rect :rgfx)]
                       (if (= o o') db (upd/update-object db o'))))
                   db (subtree-ids all-kids (filter #(collapsed? (get nodes %)) (keys placed))))
           placed))))))

(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::relayout
                (fn [db object _before]
                  (if (and (not *laying-out*) (= :mindmap (get-in object [:data :object-type])))
                    (relayout db (:parent-id object) object)
                    db)))
