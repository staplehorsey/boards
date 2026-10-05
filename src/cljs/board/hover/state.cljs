(ns board.hover.state
  "The object under the pointer. Original: board.hover.state
  (main.js:214789-214820, 446425-446580)."
  (:require [board.group.state :as group]
            [board.input.state]
            [board.group.object.state]
            [board.object.state.moving :as moving]
            [board.present.api]
            [board.resize.state.info]
            [board.object.state.transient :as transient]
            [board.selection.state]
            [board.state.access]
            [board.tool.state]
            [items.state]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn group? [object] (= :group (get-in object [:data :object-type])))

(defn- hit? [object pos]
  (let [r (get-in object [:data :rect])
        ;; A frame is also picked by its label (and grip) above it.
        label (when (= :frame (get-in object [:data :object-type])) (get-in object [:data :text-rect]))]
    (and (not (:deleted object))
         (or (and (rect/rect? r) (rect/contains-point? r pos))
             (and (rect/rect? label) (rect/contains-point? label pos))))))

(defn objects-at
  "The objects of board `file-id` under board point `pos`, topmost first.
  (The hover subscription leaves out moving objects.)
  Parts clipped away by a frame aren't hit (e2c).
  TODO(port): the original hit-tests sprites (spriteAtPoint) and per-type
  outlines (ADc), skips collapsed children (wEc), and grows small objects
  by a zoom-dependent margin."
  [db file-id pos]
  (let [objects (get-in db [::transient/objects file-id])
        items (get-in db [:items file-id :woc :items])
        ;; Objects without an order yet (being added) are on top.
        key #(or (some-> (group/absolute-order items (or (get items (:item-id %)) %)) vec) [2147483647])]
    (->> (vals objects)
         (filter #(and (hit? % pos)
                       (if-let [c (group/object-clip-rect items (or (get items (:item-id %)) %))]
                         (rect/contains-point? c pos)
                         true)))
         (sort-by key (comp - vindex/compare-keys)))))

(defn top-object-at
  "The topmost object at `pos` passing `pred` (default: any)."
  ([db file-id pos] (top-object-at db file-id pos nil))
  ([db file-id pos pred] (first (cond->> (objects-at db file-id pos) pred (filter pred)))))

(defn- near? [object {:keys [x y]}]
  (let [r (get-in object [:data :rect])]
    (and (not (:deleted object))
         (rect/rect? r)
         (<= (- (:x r) 5) x (+ (:x r) (:width r) 5))
         (<= (- (:y r) 5) y (+ (:y r) (:height r) 5)))))

(defn- in-section?
  "Whether `pos` is inside section `object`, away from its border."
  [object {:keys [x y]}]
  (let [r (get-in object [:data :rect])]
    (and (= :frame (get-in object [:data :object-type]))
         (< (+ (:x r) 5) x (- (+ (:x r) (:width r)) 5))
         (< (+ (:y r) 5) y (- (+ (:y r) (:height r)) 5)))))

(defn top-near-object-at
  "The topmost object at or within 5 of `pos` passing `pred` (default: any).
  Original: :board.hover.state/top-near-object (h2c, MQm with the default
  mouse-near-object?, LQm: the outline holds the point or meets the 10px
  square around it); outlines are taken as rects here."
  ([db file-id pos] (top-near-object-at db file-id pos nil))
  ([db file-id pos pred]
   (let [objects (get-in db [::transient/objects file-id])
         items (get-in db [:items file-id :woc :items])
         key #(or (some-> (group/absolute-order items (or (get items (:item-id %)) %)) vec) [2147483647])]
     (->> (vals objects)
          (filter #(near? % pos))
          (filter (or pred any?))
          (sort-by key (comp - vindex/compare-keys))
          ;; Inside a section, what lies in it comes first (fitted to the
          ;; original, whose hover ids come from the sprites).
          (sort-by #(in-section? % pos))
          first))))

(defn not-group? [object] (not (group? object)))

(flow/reg-sub ::top-hover-object
              (fn [db vk & [pred]]
                (when-let [p @viewport/pointer-window-pos]
                  (when (flow/sub db ::viewport/pointer-over-canvas? vk)
                    ;; Moving objects aren't hovered (KQm).
                    (let [moving (or (flow/sub db ::moving/all-moving-object-ids) #{})]
                      (top-object-at db (:file-id vk) (flow/sub db ::viewport/window->board-pos vk p)
                                     (fn [o] (and (not (moving (:item-id o))) (or (nil? pred) (pred o))))))))))

(flow/reg-sub ::hover-object-ids-set
              ;; Original: Z1c over Y1c (every object under the pointer).
              (fn [db vk]
                (when (and @viewport/pointer-window-pos (flow/sub db ::viewport/pointer-over-canvas? vk))
                  (into #{} (map :item-id) (objects-at db (:file-id vk) (flow/sub db ::viewport/pointer-pos vk))))))

(flow/reg-sub ::hover-object-id?
              ;; Original: $1c.
              (fn [ids _ id] (contains? ids id))
              (fn [vk _] [::hover-object-ids-set vk]))

(flow/reg-sub ::pointer-pos-when-hover
              ;; Original: a2c.
              (fn [{:keys [pos hover?]} _ _] (when hover? pos))
              (fn [vk id] {:pos [::viewport/pointer-pos vk] :hover? [::hover-object-id? vk id]}))

(flow/reg-sub ::top-hover-object-id(fn [db vk] (:item-id (flow/sub db ::top-hover-object vk))))

(defn active-top-hover-object
  "The object a press at window point `window-pos` lands on (groups aside),
  unless the active tool works on the board rather than on objects
  (:no-object-select?). Original: :board.hover.state/active-top-hover-object (deh)."
  [db vk window-pos]
  (when-not (:no-object-select? (flow/sub db :board.tool.state/active-pri-tool))
    (top-object-at db (:file-id vk) (flow/sub db ::viewport/window->board-pos vk window-pos) not-group?)))

(flow/reg-sub ::hover-outline-visible?
              ;; Original: m2c.
              (fn [{:keys [readwrite? selected? text-editing? selection-rect-active? freehand-tool? resizing?
                           in-active-group? object presenting?]} _vk _id]
                (boolean (and readwrite? object (not (:deleted object)) (not presenting?) (not selection-rect-active?)
                              (not selected?) (not text-editing?) (not freehand-tool?) (not resizing?)
                              in-active-group?)))
              (fn [vk id]
                {:readwrite? [:board.state.access/readwrite? vk]
                 :resizing? [:board.resize.state.info/resizing? vk]
                 :freehand-tool? [:board.tool.state/active-freehand-tool?]
                 :in-active-group? [:board.group.object.state/object-in-active-group? vk id]
                 :selected? [:board.selection.state/selected-object-id? vk id]
                 :text-editing? [:board.input.state/is-input-object-id? id vk]
                 :selection-rect-active? [:board.selection.state/selection-rect-active? vk]
                 :presenting? [:board.present.api/presenting? vk]
                 :object [:items.state/item id]}))
