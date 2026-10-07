(ns board.hover.state
  "The object under the pointer. Original: board.hover.state
  (main.js:214789-214820, 446425-446580)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.freehand.model :as freehand]
            [board.group.state :as group]
            [board.input.state]
            [board.group.object.state]
            [board.mindmap.gfx :as mindmap-gfx]
            [board.object.model :as object-model]
            [board.object.state.moving :as moving]
            [board.present.api]
            [board.resize.state.info]
            [board.object.state.transient :as transient]
            [board.selection.state]
            [board.state.access]
            [board.tool.state]
            [items.state]
            [board.viewport.state :as viewport]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defn group? [object] (= :group (get-in object [:data :object-type])))

(def ^:dynamic *selected-ids*
  "The selected objects of the viewport being hit-tested (an outline-only
  shape is hit inside only while selected)."
  #{})

(def ^:dynamic *zoom*
  "The zoom of the viewport being hit-tested (the original passes it to
  hit-object?, JQm)."
  1)

(defn frame-label-rect
  "The part of a frame's label that is hit: its last line, at least 48px (on
  screen) wide, scaled by `zoom` (the label is drawn at screen size).
  Original: Jmf (also board.frame.state/title-hit-rect)."
  [object zoom]
  (let [r (get-in object [:data :rect])
        t (get-in object [:data :text-rect])
        w (min (* 48 zoom) (:width r))
        h (* (:height t) zoom)]
    (assoc t :y (- (rect/bottom t) h) :height h :width (max w (* (:width t) zoom)))))

(defonce ^:private unipaths (js/WeakMap.))

(defn- ->unipath
  "A stored path as a unipath (cached per path)."
  [p]
  (or (.get unipaths p)
      (let [u (unipath/fromPaperJSON (js/JSON.parse (paper/->json p)))]
        (.set unipaths p u)
        u)))

(defn- outline
  "What the object is hit by: its :outline-path, :outline-rect, :path, or
  its rect. Original: ADc."
  [object]
  (let [{:keys [outline-path outline-rect path rect]} (:data object)]
    (cond
      (paper/path? outline-path) (->unipath outline-path)
      (rect/rect? outline-rect) outline-rect
      (paper/path? path) (->unipath path)
      (rect/rect? rect) rect)))

(defn- outline-contains?
  "Original: d2c (ADc with Pqb)."
  [object pos]
  (let [o (outline object)]
    (cond
      (map? o) (rect/contains-point? o pos)
      o (.contains ^js o (clj->js pos)))))

(defn- near-path?
  "Whether `pos` is within `d` of the object's path. Original: b2c."
  [object pos d]
  (when-let [p (get-in object [:data :path])]
    (when (paper/path? p)
      (when-let [l (.getNearestLocation ^js (->unipath p) (clj->js pos))]
        (let [q (.-point l)]
          (<= (js/Math.hypot (- (.-x q) (:x pos)) (- (.-y q) (:y pos))) d))))))

(defn- children? [items object]
  (some #(and (= (:item-id object) (get-in % [:data :parent-object-id])) (not (:deleted %))
              (= :mindmap (get-in % [:data :object-type])))
        (vals items)))

(defmulti hit-object?
  "Whether board point `pos` hits `object`. Original:
  board.hover.state/hit-object? (JQm).
  Annotations (cUg) are in board.wireframe.element.decor; sequence diagram
  actors ($7e) in board.sequence-diagram.actor."
  (fn [_items object _pos] (get-in object [:data :object-type])))

(defmethod hit-object? :default [_ object pos] (outline-contains? object pos))

(defmethod hit-object? :connector [_ object pos]
  ;; Its label (padded more with a label background), or near its line:
  ;; within 16 of a filled one, else 6. Original: Y0d with P6b and b2c.
  (let [{:keys [text-rect style path]} (:data object)
        filled? (= :fill (:deco style))
        pad (if (and (not filled?) (:bg-deco style)) {:left 12 :top 8 :right 12 :bottom 8} {:left 4 :top 2 :right 4 :bottom 2})]
    (or (and (rect/rect? text-rect) (pos? (:width text-rect)) (rect/contains-point? (rect/outset text-rect pad) pos))
        (if (paper/path? path)
          (near-path? object pos (if filled? 16 6))
          (some-> (get-in object [:data :rect]) (rect/contains-point? pos))))))

(defmethod hit-object? :frame [_ object pos]
  ;; A frame is also picked by its label (and grip) above it. Original: Kmf.
  (let [label (get-in object [:data :text-rect])]
    (or (some-> (get-in object [:data :rect]) (rect/contains-point? pos))
        (and (rect/rect? label) (rect/contains-point? (frame-label-rect object *zoom*) pos)))))

(defmethod hit-object? :mindmap [items object pos]
  ;; The node, near its collapse button, or its count badge. Original: the
  ;; :mindmap JQm with G_g and I_g.
  (or (some-> (get-in object [:data :rect]) (rect/contains-point? pos))
      (if (mindmap-gfx/collapsed? object)
        (some-> (mindmap-gfx/collapsed-badge-rect object false) (rect/contains-point? pos))
        (and (not (get-in object [:data :is-root?]))
             (children? items object)
             (mindmap-gfx/in-circle? (mindmap-gfx/collapse-button object false) pos 30)))))

(defmethod hit-object? :freehand [_ object pos]
  ;; Near the stroke. Original: b2c with LOg.
  (near-path? object pos (max (/ (freehand/stroke-width (get-in object [:data :style])) 2) 6)))

(defmethod hit-object? :w-divider [_ object pos]
  ;; Near the line. Original: c2c.
  (near-path? object pos 6))

;; Near either diagonal. Original: c2c (:w-cross).
(defmethod hit-object? :w-cross [_ object pos]
  (near-path? object pos 6))

(defmethod hit-object? :shape [_ object pos]
  ;; An unfilled outline shape that isn't selected is hit on its text, its
  ;; icon and near its outline; others anywhere inside. Original: the :shape
  ;; JQm with Gwb and AUe.
  (let [{:keys [style text-content-rect text-rect icon-rect]} (:data object)]
    (if (and (#{:outline :dashes} (:deco style)) (:no-fill? style)
             (not (contains? *selected-ids* (:item-id object))))
      (let [in-box (fn [r] (when (rect/rect? r)
                             (let [d (/ (or (:stroke-width style) 2) 2)]
                               (and (rect/contains-point? (rect/outset r {:left d :right d :top d :bottom d}) pos)
                                    (outline-contains? object pos)))))]
        (or (and (seq (get-in object [:data :content])) (in-box (or text-content-rect text-rect)))
            (in-box icon-rect)
            (near-path? object pos 6)))
      (outline-contains? object pos))))

(defn- hover-margin
  "How far from the pointer an object's rect may be and still be hit: nothing
  hits from further away than its label, handle or line reaches."
  []
  (+ 300 (* 40 (or *zoom* 1))))

(defn- near-enough?
  "Whether `pos` is anywhere near the object's rect (see hover-margin). A cheap
  test ahead of the real one, after the spatial index has found the objects
  around the pointer."
  [object {:keys [x y]}]
  (let [r (if (= :sd-actor (get-in object [:data :object-type]))
            (object-model/full-rect object)
            (get-in object [:data :rect]))
        margin (hover-margin)]
    (or (not (map? r))
        (and (<= (- (:x r) margin) x (+ (:x r) (:width r) margin))
             (<= (- (:y r) margin) y (+ (:y r) (:height r) margin))))))

(defn- hit? [items object pos]
  (and (not (:deleted object)) (near-enough? object pos) (hit-object? items object pos)))

(defn- objects-at*
  "The objects of board `file-id` under board point `pos`, topmost first.
  (The hover subscription leaves out moving objects.)
  Parts clipped away by a frame aren't hit (e2c).
  Nodes inside collapsed mind map nodes have no rect, so aren't hit (wEc).
  (A frame's label is hit at its on-screen size, by *zoom*.)"
  [db file-id pos]
  (let [objects (get-in db [::transient/objects file-id])
        items (get-in db [:items file-id :woc :items])
        ;; Objects without an order yet (being added) are on top.
        key #(or (some-> (group/absolute-order items (or (get items (:item-id %)) %)) vec) [2147483647])]
    (->> (transient/near db file-id pos (hover-margin))
         (filter #(and (hit? items % pos)
                       (if-let [c (group/object-clip-rect items (or (get items (:item-id %)) %))]
                         (rect/contains-point? c pos)
                         true)))
         (sort-by key (comp - vindex/compare-keys)))))


(defonce ^:private last-objects-at (atom nil))

(defn objects-at
  "As objects-at*, remembering the last answer: many subscriptions ask for the
  same board point in the same db after each change (the hover layer, the
  guides, every mind map node), and each would scan the whole board."
  [db file-id pos]
  (let [objects (get-in db [::transient/objects file-id])
        items (get-in db [:items file-id :woc :items])
        {:keys [args result]} @last-objects-at
        [o i p z s f] args]
    (if (and args (identical? o objects) (identical? i items) (= p pos) (= z *zoom*) (or (identical? s *selected-ids*) (= s *selected-ids*)) (= f file-id))
      result
      (let [result (doall (objects-at* db file-id pos))]
        (reset! last-objects-at {:args [objects items pos *zoom* *selected-ids* file-id] :result result})
        result))))

(defn top-object-at
  "The topmost object at `pos` passing `pred` (default: any)."
  ([db file-id pos] (top-object-at db file-id pos nil))
  ([db file-id pos pred] (first (cond->> (objects-at db file-id pos) pred (filter pred)))))

(defn- near? [object {:keys [x y]}]
  ;; (An actor's lifeline hangs below its box: LQm is its own test, $7e.)
  (let [r (if (= :sd-actor (get-in object [:data :object-type]))
            (object-model/full-rect object)
            (get-in object [:data :rect]))]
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
     (->> (transient/near db file-id pos 5)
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
                      (binding [*selected-ids* (or (flow/sub db :board.selection.state/selected-object-ids vk) #{})
                               *zoom* (flow/sub db ::viewport/zoom vk)]
                        (top-object-at db (:file-id vk) (flow/sub db ::viewport/window->board-pos vk p)
                                       (fn [o] (and (not (moving (:item-id o))) (or (nil? pred) (pred o)))))))))))

(flow/reg-sub ::hover-object-ids-set
              ;; Original: Z1c over Y1c (every object under the pointer).
              (fn [db vk]
                (when (and @viewport/pointer-window-pos (flow/sub db ::viewport/pointer-over-canvas? vk))
                  (binding [*zoom* (flow/sub db ::viewport/zoom vk)]
                    (into #{} (map :item-id) (objects-at db (:file-id vk) (flow/sub db ::viewport/pointer-pos vk)))))))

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
    (binding [*selected-ids* (or (flow/sub db :board.selection.state/selected-object-ids vk) #{})
             *zoom* (flow/sub db ::viewport/zoom vk)]
      (top-object-at db (:file-id vk) (flow/sub db ::viewport/window->board-pos vk window-pos) not-group?))))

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
