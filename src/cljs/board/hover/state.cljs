(ns board.hover.state
  "The object under the pointer. Original: board.hover.state
  (main.js:214789-214820, 446425-446580)."
  (:require [board.group.state :as group]
            [board.input.state]
            [board.group.object.state]
            [board.mindmap.gfx :as mindmap-gfx]
            [board.object.state.moving :as moving]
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

(defn- mindmap-button-hit?
  "Whether `pos` is on a mind map node's collapse button (a node with
  children) or its collapsed count badge, which belong to the node's sprite."
  [items object pos]
  (when (= :mindmap (get-in object [:data :object-type]))
    (if (mindmap-gfx/collapsed? object)
      (when-let [r (mindmap-gfx/collapsed-badge-rect object false)] (rect/contains-point? r pos))
      (and (not (get-in object [:data :is-root?]))
           (some #(and (= (:item-id object) (get-in % [:data :parent-object-id])) (not (:deleted %))
                       (= :mindmap (get-in % [:data :object-type])))
                 (vals items))
           (mindmap-gfx/in-circle? (mindmap-gfx/collapse-button object false) pos)))))

(defn- hit? [items object pos]
  (let [r (get-in object [:data :rect])
        ;; A frame is also picked by its label (and grip) above it.
        label (when (= :frame (get-in object [:data :object-type])) (get-in object [:data :text-rect]))]
    (and (not (:deleted object))
         (or (and (rect/rect? r) (rect/contains-point? r pos))
             (and (rect/rect? label) (rect/contains-point? label pos))
             (mindmap-button-hit? items object pos)))))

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
         (filter #(and (hit? items % pos)
                       (if-let [c (group/object-clip-rect items (or (get items (:item-id %)) %))]
                         (rect/contains-point? c pos)
                         true)))
         (sort-by key (comp - vindex/compare-keys)))))

(defn top-object-at
  "The topmost object at `pos` passing `pred` (default: any)."
  ([db file-id pos] (top-object-at db file-id pos nil))
  ([db file-id pos pred] (first (cond->> (objects-at db file-id pos) pred (filter pred)))))

(defn not-group? [object] (not (group? object)))

(flow/reg-sub ::top-hover-object
              (fn [db vk & [pred]]
                (when-let [p @viewport/pointer-window-pos]
                  (when (flow/sub db ::viewport/pointer-over-canvas? vk)
                    ;; Moving objects aren't hovered (KQm).
                    (let [moving (or (flow/sub db ::moving/all-moving-object-ids) #{})]
                      (top-object-at db (:file-id vk) (flow/sub db ::viewport/window->board-pos vk p)
                                     (fn [o] (and (not (moving (:item-id o))) (or (nil? pred) (pred o))))))))))

(flow/reg-sub ::top-hover-object-id (fn [db vk] (:item-id (flow/sub db ::top-hover-object vk))))

(defn active-top-hover-object
  "The object a press at window point `window-pos` lands on (groups aside),
  unless the active tool works on the board rather than on objects
  (:no-object-select?). Original: :board.hover.state/active-top-hover-object (deh)."
  [db vk window-pos]
  (when-not (:no-object-select? (flow/sub db :board.tool.state/active-pri-tool))
    (top-object-at db (:file-id vk) (flow/sub db ::viewport/window->board-pos vk window-pos) not-group?)))

(flow/reg-sub ::hover-outline-visible?
              ;; Original: m2c.
              ;; TODO(port): presenting (presenting isn't ported).
              (fn [{:keys [readwrite? selected? text-editing? selection-rect-active? freehand-tool? resizing?
                           in-active-group? object]} _vk _id]
                (boolean (and readwrite? object (not (:deleted object)) (not selection-rect-active?)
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
                 :object [:items.state/item id]}))
