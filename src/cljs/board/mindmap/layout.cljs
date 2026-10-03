(ns board.mindmap.layout
  "Laying out a mind map: children stack beside their parent, centred on it,
  each subtree as tall as its container; each child draws the branch line
  from its parent. Runs whenever a node changes. Original: the horizontal
  layout of board.mindmap (Xue/IUc, main.js:240990-241130) and its lines
  and clip paths (dnf, cnf).
  TODO(port): vertical layouts, left sides and balanced maps, collapsing,
  straight and elbow lines, the spread of lines from non-root parents with
  several children (only the root's is known), and dragging nodes."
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

(defn- subtree-height [nodes kids id]
  (let [o (get nodes id)]
    (max (+ (:height (rect o)) (* 2 (vmargin (level o))))
         (reduce + 0 (map #(subtree-height nodes kids %) (get kids id))))))

(defn- place
  "Rects and containers for `id`'s subtree with the node at `x`, centred on
  `center-y`: {id {:rect :container-rect}}."
  [nodes kids id x center-y]
  (let [o (get nodes id)
        {:keys [width height]} (rect o)
        r {:x x :y (- center-y (/ height 2)) :width width :height height}
        hs (map #(subtree-height nodes kids %) (get kids id))
        total (reduce + 0 hs)
        placed (second
                (reduce (fn [[top acc] [cid ch]]
                          [(+ top ch) (merge acc (place nodes kids cid (+ (right r) gap) (+ top (/ ch 2))))])
                        [(- center-y (/ total 2)) {}]
                        (map vector (get kids id) hs)))
        own-h (subtree-height nodes kids id)
        extent (reduce max (right r) (map (comp right :container-rect) (vals placed)))]
    (assoc placed id {:rect r :container-rect {:x x :y (- center-y (/ own-h 2)) :width (- extent x) :height own-h}})))

(defn- rounded-rect-d
  "The original's rounded rect path string for a clip (QZc)."
  [{:keys [x y width height]} r]
  (let [x2 (+ x width) y2 (+ y height) h (/ r 2)]
    (str "M " (- x2 r) " " y " L " x2 " " (+ y r) " L " x2 " " (- y2 r)
         " C " x2 " " (- y2 h) "  " (- x2 h) " " y2 "  " (- x2 r) " " y2 " L " (- x2 r) " " y2
         " L " (+ x r) " " y2 " C " (+ x h) " " y2 "  " x " " (- y2 h) "  " x " " (- y2 r) " L " x " " (- y2 r)
         " L " x " " (+ y r) " C " x " " (+ y h) "  " (+ x h) " " y "  " (+ x r) " " y " L " (+ x r) " " y
         " L " (- x2 r) " " y " C " (- x2 h) " " y "  " x2 " " (+ y h) "  " x2 " " (+ y r) " L " x2 " " (+ y r) " z")))

(defn- relative [r {:keys [x y]}] (-> r (update :x - x) (update :y - y)))

(defn- union [a b]
  (let [x (min (:x a) (:x b)) y (min (:y a) (:y b))]
    {:x x :y y :width (- (max (right a) (right b)) x)
     :height (- (max (+ (:y a) (:height a)) (+ (:y b) (:height b))) y)}))

(defn- branch
  "The connector rect and line element of child `c` (rect `cr`) under parent
  rect `pr`."
  [theme c cr parent pr]
  (let [root? (zero? (level parent))
        ey (cy cr)
        ;; Lines from the root fan out: they start up to 12px towards their
        ;; child (a quarter of the way), and a little further in. Fitted to
        ;; the original's numbers for children 36 and 72px off centre.
        dy0 (- ey (cy pr))
        spread (if root? (* (js/Math.sign dy0) (min 12 (/ (js/Math.abs dy0) 4))) 0)
        sx (if root? (- (right pr) root-inset (* (js/Math.abs spread) (/ 13 60))) (right pr))
        sy (+ (cy pr) spread)
        ex (:x cr)
        dx (r5 (- ex sx)) dy (r5 (- ey sy))
        lx (r5 (- sx ex)) ly (r5 (- sy (:y cr)))
        color (or (get-in c [:data :style :color]) (get-in c [:data :inherited-style :color]) :default)
        tok (token/token-str :bg color)
        stroke (token/token->csscol :bg color theme :light)
        line {:d (if root?
                   (str "M" lx "," ly "c80,0 " (r5 (- dx 80)) "," dy " " dx "," dy)
                   (str "M" lx "," ly "h10c40,0 " (r5 (- dx 60)) "," dy " " (r5 (- dx 20)) "," dy "h10"))
              :data-stroke tok :fill :none :stroke stroke :stroke-linecap :round :stroke-linejoin :round
              :stroke-width 4}
        conn {:x lx :y (min ly (r5 (- ey (:y cr)))) :width dx :height (js/Math.abs dy)}]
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

(defn- render-ctx [db board-id]
  {:theme (flow/sub db :theme.state/theme board-id) :user-id (flow/sub db :account.state.user/user-id)})

(def ^:dynamic ^:private *laying-out* false)

(defn relayout
  "Lays out the map `object` belongs to, saving the nodes that change."
  [db board-id object]
  (binding [*laying-out* true]
    (let [nodes (mindmap-nodes db board-id)
          root (root-of nodes (get nodes (:item-id object) object))
          kids (children-index nodes)
          r (rect root)]
      (if-not (and r (number? (:x r)) (contains? nodes (:item-id root)))
        db
        (let [placed (place nodes kids (:item-id root) (:x r) (cy r))
              ctx (render-ctx db board-id)
              parent-of #(get nodes (get-in % [:data :parent-object-id]))]
          (reduce
           (fn [db [id {pr :rect cont :container-rect}]]
             (let [o (get nodes id)
                   moved (render/render-object (assoc-in o [:data :rect] pr) ctx)
                   laid (if-let [p (when (pos? (level o)) (parent-of o))]
                          (let [{:keys [connector-rect line]} (branch (:theme ctx) o pr p (get-in placed [(:item-id p) :rect]))]
                            (-> moved
                                (assoc-in [:data :connector-rect] connector-rect)
                                (assoc-in [:data :rgfx 1] line)))
                          moved)
                   laid (assoc-in laid [:data :container-rect] cont)]
               (if (= laid o) db (upd/update-object db laid))))
           db placed))))))

(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::relayout
                (fn [db object _before]
                  (if (and (not *laying-out*) (= :mindmap (get-in object [:data :object-type])))
                    (relayout db (:parent-id object) object)
                    db)))
