(ns board.comment.cluster
  "Clusters of comment badges where threads overlap. Original:
  board.comment.cluster.state (free-standing-clusters WZh, the clusters of an
  object's threads SZh, merging near ones UZh, comment->cluster, the badge
  size J_h, the cluster badge radius g_h and its spacing h_h).
  A thread is a head {:id :object-id :pos} (its badge's centre on the board).
  Threads on one object make a cluster at the object's corner; the others
  whose badges come near each other (their badge rectangles, grown by one
  badge, meet) make clusters too, while the board is not zoomed in past 200%
  (zoom here is board units per pixel, as the viewport's); clusters near
  each other (within 60 pixels) merge. A cluster is {:id :pos :ids #{…}
  :object-id}.")

(def badge-radius "A badge's radius in pixels. Original: J_h (19 * zoom board units)." 19)

(defn badge-size
  "A badge's radius on the board at `zoom`."
  [zoom]
  (* badge-radius zoom))

(defn cluster-radius
  "The radius of a cluster's badge on the board. Original: g_h (30 pixels,
  at most 6 board units per pixel of zoom)."
  [zoom]
  (* 30 (min 6 zoom)))

(defn cluster-spacing
  "Between the badges of an expanded cluster. Original: h_h."
  [zoom]
  (* 6 zoom))

(defn badge-rect
  "The square a badge at `pos` takes. Original: comment-badge-rect (xek)."
  [{:keys [x y]} zoom]
  (let [r (badge-size zoom)]
    {:x (- x r) :y (- y r) :width (* 2 r) :height (* 2 r)}))

(defn- outset [{:keys [x y width height]} d]
  {:x (- x d) :y (- y d) :width (+ width (* 2 d)) :height (+ height (* 2 d))})

(defn- intersects? [a b]
  (and (< (:x a) (+ (:x b) (:width b))) (< (:x b) (+ (:x a) (:width a)))
       (< (:y a) (+ (:y b) (:height b))) (< (:y b) (+ (:y a) (:height a)))))

(defn- bounding-center [positions]
  (let [xs (map :x positions) ys (map :y positions)]
    {:x (/ (+ (apply min xs) (apply max xs)) 2) :y (/ (+ (apply min ys) (apply max ys)) 2)}))

(defn- hash-id
  "A stable id for a cluster of `ids` on `object-id`. Original: `$W.cb` of {Q1i ids, Gw object}."
  [ids object-id]
  (str (hash [(vec (sort (map str ids))) (some-> object-id str)])))

(defn make-cluster
  "Original: QZh."
  [pos ids object-id]
  {:id (hash-id ids object-id) :pos pos :ids (set ids) :object-id object-id})

(defn- common-object [heads]
  (let [objects (set (map :object-id heads))]
    (when (= 1 (count objects)) (first objects))))

(defn object-clusters
  "A cluster for each object that has more than one thread, at the object's
  anchor `(anchor-of object-id)`. Original: SZh."
  [heads anchor-of]
  (vec (for [[object-id group] (group-by :object-id (filter :object-id heads))
             :when (> (count group) 1)
             :let [pos (anchor-of object-id)]
             :when pos]
         (make-cluster pos (map :id group) object-id))))

(defn free-clusters
  "Clusters of the heads (not already in a cluster) whose badges overlap: in
  order, each takes every other head whose badge meets its badge grown by 38
  pixels; two or more make a cluster at the centre of their badges. Nothing
  when zoomed in past 200%. Original: WZh."
  [heads zoom taken]
  (if-not (> zoom 0.5)
    []
    (let [size (* 38 zoom)]
      (loop [remaining (remove #(contains? taken (:id %)) heads) used #{} out []]
        (if-let [head (first remaining)]
          (let [area (outset (badge-rect (:pos head) zoom) size)
                group (filter #(and (not (contains? used (:id %)))
                                    (intersects? area (badge-rect (:pos %) zoom)))
                              remaining)]
            (if (> (count group) 1)
              (recur (remove (set (map :id group)) remaining)
                     (into used (map :id) group)
                     (conj out (make-cluster (bounding-center (map :pos group)) (map :id group) (common-object group))))
              (recur (rest remaining) used out)))
          out)))))

(defn- distance [a b]
  (js/Math.hypot (- (:x a) (:x b)) (- (:y a) (:y b))))

(defn merge-clusters
  "Merges clusters whose positions are within 60 pixels, the first of a group
  keeping its position. Original: UZh."
  [clusters zoom]
  (if (< (count clusters) 2)
    (vec clusters)
    (loop [remaining (vec clusters) out []]
      (if-let [head (first remaining)]
        (let [near (filter #(< (distance (:pos head) (:pos %)) (* 60 zoom)) (rest remaining))
              group (cons head near)
              ids (into #{} (mapcat :ids) group)
              objects (set (map :object-id group))]
          (recur (vec (remove (set near) (rest remaining)))
                 (conj out (make-cluster (:pos head) ids (when (= 1 (count objects)) (first objects))))))
        out))))

(defn clusters
  "All the clusters of `heads` at `zoom`. Original: ZZh (the object's clusters
  and the free-standing ones, merged)."
  [heads zoom anchor-of]
  (let [by-object (object-clusters heads anchor-of)
        taken (into #{} (mapcat :ids) by-object)
        free (free-clusters heads zoom taken)
        all (merge-clusters (into by-object free) zoom)
        ;; A cluster on an object sits at the object's anchor.
        placed (mapv (fn [c] (if-let [pos (some-> (:object-id c) anchor-of)] (assoc c :pos pos) c)) all)]
    placed))

(defn cluster-of
  "The cluster holding thread `id`, if any. Original: comment->cluster (ejk)."
  [clusters id]
  (some #(when (contains? (:ids %) id) %) clusters))

(defn avatar-positions
  "Where the (up to three) avatars of a collapsed cluster at `pos` go: on a
  ring of radius `ring`, two opposite, three apart by 120 degrees starting at
  210. Original: M_h."
  [pos n ring]
  (let [n (min 3 n)
        start (if (= 2 n) 0 210)
        step (/ 360 n)]
    (vec (for [i (range n)
               :let [a (* (/ js/Math.PI 180) (+ start (* i step)))]]
           {:x (+ (:x pos) (* ring (js/Math.cos a))) :y (+ (:y pos) (* ring (js/Math.sin a)))}))))

(defn expanded-position
  "The badge at index `idx` of an expanded cluster at `pos`: in a column
  down from it. Original: clustered-position (j_h)."
  [pos idx zoom]
  (update pos :y + (* idx (+ (* 2 (badge-size zoom)) (cluster-spacing zoom)))))
