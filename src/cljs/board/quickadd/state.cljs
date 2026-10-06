(ns board.quickadd.state
  "Adding a connected object beside a shape (alt-arrows, the quick-add
  buttons): a copy of the shape in that direction, or an object already
  there, joined by an elbow connector. Original: t1d/k1d/p1d (main.js:
  232431-232530) and OLg (main.js:308614).
  The new object is a copy without its text (p1d with n1d): an object with
  blocks gets one empty paragraph (YFb), as copy-object does. A table is
  not one of the objects quick add supports (v1d), so it has no cells to
  clear here."
  (:require [board.connector.state.add :as connector-add]
            [board.input.state]
            [board.object.model :as object-model]
            [board.object.render :as render]
            [board.object.state.add]
            [board.object.state.transient :as transient]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state]
            [board.undo.state]
            [board.viewport.state]
            [geom.rect :as rect]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(flow/reg-sub ::over-zoom-threshold?
              ;; Original: a1d; quick add hides when zoomed far out.
              (fn [zoom _vk] (<= zoom 4))
              (fn [vk] [:board.viewport.state/zoom vk]))

(flow/reg-sub ::flip-quickadd-dir? (fn [db _] (::flip-quickadd-dir? db)))

(def ^:private perpendicular "Original: i1d." {:right :down :down :right :left :down :up :right})
(def ^:private opposite {:up :down :down :up :left :right :right :left})

(defn next-to
  "`r` placed `dist` (default 96) past `from` in `dir`. Original: f1d."
  ([from r dir] (next-to from r dir 96))
  ([from r dir dist]
   (case dir
     :up (assoc r :y (- (:y from) dist (:height r)))
     :down (assoc r :y (+ (:y from) (:height from) dist))
     :left (assoc r :x (- (:x from) dist (:width r)))
     :right (assoc r :x (+ (:x from) (:width from) dist)))))

(defn- connectable?
  "Original: uEd (board.connector.model.shared/connectable?)."
  [object]
  (and (not (object-model/locked? object))
       (not (#{:connector :group :sequence-diagram} (get-in object [:data :object-type])))))

(defn- touching
  "Connectable objects touching `r`, other than `ignore`. Original: d1d."
  [db board-id r ignore]
  (for [[id o] (get-in db [::transient/objects board-id])
        :let [or (get-in o [:data :rect])]
        :when (and (not (ignore id)) (not (:deleted o)) (rect/rect? or) (rect/intersects? or r) (connectable? o))]
    o))

(def ^:private branches
  "Which way the new object branches off, by direction and the side it was
  placed on. Original: j1d."
  {:up {:right :left :left :right}
   :right {:down :left :up :right}
   :down {:right :right :left :left}
   :left {:down :right :up :left}})

(defn- free-spot
  "A spot for the new object beside the ones in the way, stepping sideways,
  and the way it branches off (:left or :right). Original: k1d."
  [db board-id dir ph in-the-way ignore]
  (let [flip? (flow/sub db ::flip-quickadd-dir?)]
    (loop [i 0 objs in-the-way side (perpendicular dir) first-side? true]
      (let [v (next-to (rect/bounding-rect (map #(get-in % [:data :rect]) objs)) ph side 48)
            y (touching db board-id v ignore)]
        (cond
          (or (> i 44) (and (empty? y) (or (not flip?) (not first-side?)))) [v (get-in branches [dir side])]
          (and (empty? y) flip?) (recur (inc i) in-the-way (opposite side) false)
          :else (recur (inc i) (concat objs y) (if first-side? (opposite side) side) first-side?))))))

(defn- end-rel
  "Where a connector meets an object on the side facing `dir`. Original: l1d."
  [dir end]
  (let [from? (= :from end)]
    (case dir
      :up {:rx 0.5 :ry (if from? 0 1) :a :y}
      :down {:rx 0.5 :ry (if from? 1 0) :a :y}
      :left {:rx (if from? 0 1) :ry 0.5 :a :x}
      :right {:rx (if from? 1 0) :ry 0.5 :a :x})))

(defn copy-object
  "A new object like `object` at `r`, without its text. Original: p1d/n1d."
  [db object r]
  (let [copy {:item-id (random-uuid) :parent-id (:parent-id object) :item-type :object
              :data (-> (:data object)
                        (dissoc :text-rect)
                        (assoc :rect r)
                        ;; A new empty paragraph (n1d/bxb).
                        (assoc :content {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content []}}))}]
    (render/render-object copy (placeholder/render-context db (:parent-id object)))))

(defn- connected? [db board-id a b]
  (some (fn [[_ o]]
          (and (= :connector (get-in o [:data :object-type])) (not (:deleted o))
               (= #{a b} #{(get-in o [:data :from-id]) (get-in o [:data :to-id])})))
        (get-in db [::transient/objects board-id])))

(defn plan
  "What adding in `dir` from `object` does: {:connector :to-object
  :existing-object? :branch}. Original: t1d."
  [db vk object dir]
  (let [board-id (:parent-id object)
        from-rect (get-in object [:data :rect])
        ph (next-to from-rect from-rect dir)
        ignore #{(:item-id object)}
        in-the-way (touching db board-id ph ignore)
        existing (let [free (remove #(connected? db board-id (:item-id object) (:item-id %)) in-the-way)]
                   (if (#{:left :down} dir) (last free) (first free)))
        [r branch] (if (and (not existing) (seq in-the-way)) (free-spot db board-id dir ph in-the-way ignore) [ph nil])
        to (or existing (copy-object db object r))
        rel->pos (fn [o {:keys [rx ry]}]
                   (let [{:keys [x y width height]} (get-in o [:data :rect])]
                     {:x (+ x (* rx width)) :y (+ y (* ry height))}))
        from-rel (end-rel dir :from)
        to-rel (end-rel dir :to)
        connector (connector-add/preview db vk {:id (random-uuid)
                                                :from {:pos (rel->pos object from-rel) :object object :rel from-rel}
                                                :to {:pos (rel->pos to to-rel) :object to :rel to-rel}})]
    {:connector connector :to-object to :existing-object? (boolean existing) :from-object object :dir dir
     :branch branch}))

(defn- frame? [o] (= :frame (get-in o [:data :object-type])))

(defn- ids-in
  "Ids of the live objects inside (or with `touching?`, touching) `r`."
  [db board-id r touching? exclude]
  (set (for [[id o] (get-in db [:items board-id :woc :items])
             :let [orr (get-in o [:data :rect])]
             :when (and (not= id exclude) (not (:deleted o)) (rect/rect? orr)
                        (if touching? (rect/intersects? orr r) (rect/contains-rect? r orr)))]
         id)))

(defn try-to-expand-section
  "Grows section `frame-id` to take `r` when that takes in no other objects.
  Original: C1d."
  [db frame-id r]
  (let [f (some (fn [[_ items]] (get-in items [:woc :items frame-id])) (:items db))]
    (if (and f (frame? f) (not (object-model/locked? f)))
      (let [board-id (:parent-id f)
            k (get-in f [:data :rect])
            m (rect/bounding-rect [k r])]
        (if (and (= (ids-in db board-id k false frame-id) (ids-in db board-id m false frame-id))
                 (= (ids-in db board-id k true frame-id) (ids-in db board-id m true frame-id)))
          (upd/update-object db (render/render-object (assoc-in f [:data :rect] m)
                                                      (placeholder/render-context db board-id)))
          db))
      db)))

(flow/reg-event ::try-to-expand-section try-to-expand-section)

(defn add-in-direction!
  "Adds the planned object and connector, selects the object and edits a new
  one, each step its own event. Original: OLg."
  [vk {:keys [connector to-object existing-object? from-object dir]}]
  (when-not existing-object?
    (flow/dispatch-sync :board.input.state/unset-input-object-id)
    ;; The section the shape is in grows to take the new one (24px past it).
    (when-let [parent (get-in from-object [:data :parent-object-id])]
      (let [axis (if (#{:left :right} dir) :x :y)
            size (if (= :x axis) :width :height)
            r (-> (get-in to-object [:data :rect]) (update axis - 24) (update size + 48))]
        (flow/dispatch ::try-to-expand-section parent r)))
    (flow/dispatch :board.object.state.add/add-object to-object))
  (flow/dispatch :board.object.state.add/add-object connector)
  (flow/dispatch :board.viewport.state/scroll-object-into-view vk to-object)
  (flow/dispatch :board.selection.state/select-object vk to-object)
  (when-not existing-object?
    (flow/dispatch-sync :board.input.state/set-input-object-id (:item-id to-object) vk :force? true :first-edit? true))
  (flow/dispatch :board.undo.state/reg-checkpoint))
