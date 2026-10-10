(ns board.resize.state
  "Resizing objects. Original: board.resize.state (resize-objects-inplace
  c$e, Y9e; main.js:232855-232898).
  Aspect locking (lock-aspect?), minimum sizes (min-size) and nested
  objects scaling with their parent follow the original.
  A connector in the resized selection scales with it (W9e); so does an
  actor's lifeline, which `adjust-resized` keeps below its connectors
  (board.sequence-diagram.state).
  Wireframe components, annotations and tables have their on-resize methods
  in their own namespaces (board.wireframe.element.*, board.table.render).
  A resized object whose content makes it larger than the rect it was
  resized to keeps the edge opposite the handle (the end of m7b; M9e's
  content minimum for the right and bottom is the rendering itself)."
  (:require [board.attachment.model :as attachment]
            [board.connector.model :as connector]
            [board.frame.model :as frame]
            [board.grid.state]
            [board.guides.model :as guides]
            [board.guides.state :as guides-state]
            [board.guides.state.alignment :as alignment]
            [board.guides.state.spacing :as spacing]
            [board.group.state :as group]
            [board.multiplayer.state :as mp]
            [board.object.state.add :as object-add]
            [board.resize.model :refer [align opposite anchor-rendered content-min-size fits? from-left-or-top? with-content-min]]
            [board.resize.state.info :as info]
            [board.tool.state]
            [red.hooks :as hooks]
            [geom.rect :as rect]
            [board.pointer.state.busy]
            [board.freehand.model :as freehand]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [theme.state]
            [uni.flow :as flow]))

(defmulti on-resize
  "The object after a resize to its new rect. Original: W9e."
  (fn [object] (get-in object [:data :object-type])))
(defmethod on-resize :default [object] object)
;; A resized shape keeps its new size as the size it was drawn at.
(defmethod on-resize :shape [object]
  (assoc-in object [:data :ideal-size] (select-keys (get-in object [:data :rect]) [:width :height])))
;; A resized text keeps its width (no longer autosized).
(defmethod on-resize :freehand [object] (freehand/fit-to-rect object))
(defmethod on-resize :text [object] (update object :data dissoc :autosize))
;; A resized sticky keeps its size (no longer autosized).
(defmethod on-resize :simple-note [object]
  (-> object
      (update :data dissoc :autosize)
      (assoc-in [:data :ideal-size] (select-keys (get-in object [:data :rect]) [:width :height]))))

(defmulti lock-aspect?
  "Whether an object always keeps its aspect ratio. Original: k7b."
  (fn [object] (get-in object [:data :object-type])))
(defmethod lock-aspect? :default [object] (boolean (get-in object [:data :lock-aspect])))
;; Sticky notes and freehand drawings resize freely (shift locks them).
(doseq [t [:image :icon :w-icon]]
  (defmethod lock-aspect? t [_] true))
;; Attachments showing an image or video lock too (k7b).
(defmethod lock-aspect? :attachment [object] (boolean (attachment/media? object)))

(defmulti min-size
  "The smallest an object resizes to. Original: ux."
  (fn [object] (get-in object [:data :object-type])))
(defmethod min-size :default [_] nil)
(defmethod min-size :simple-note [_] {:width 48 :height 48})
(defmethod min-size :shape [_] {:width 4 :height 4})
(defmethod min-size :text [_] {:width 16 :height 16})
(defmethod min-size :frame [object] (frame/min-size object))
;; Original: ux. A picture, a video's frame or a file's card.
(defmethod min-size :attachment [object]
  (case (attachment/kind (attachment/attachment object))
    :image {:width 4 :height 4}
    :video {:width 288 :height 162}
    {:width 150 :height 56}))

(defn- reroute-connectors
  "Re-routes the connectors attached to resized `object`. Original: O9e."
  [db {:keys [parent-id item-id]}]
  (let [items (get-in db [:items parent-id :woc :items])
        theme (flow/sub db :theme.state/theme parent-id)]
    (reduce (fn [db [_ c]]
              (if (and (= :connector (get-in c [:data :object-type])) (not (:deleted c))
                       (connector/attached? c item-id))
                (let [routed (connector/reroute c #(get-in db [:items parent-id :woc :items %]) theme (connector/items-siblings items))]
                  (if (= routed c) db (upd/update-object db routed)))
                db))
            db items)))

(defn- scale-connector
  "Connector `c` inside selection rect `from` carried along when that becomes
  `to`: its waypoints, elbow runs and free ends keep their place inside it
  (an end attached to an object follows the object). Original: the :connector
  W9e (b7b over the connector's own rect)."
  [c from to]
  (let [sx (if (pos? (:width from)) (/ (:width to) (:width from)) 1)
        sy (if (pos? (:height from)) (/ (:height to) (:height from)) 1)
        x (fn [v] (+ (:x to) (* sx (- v (:x from)))))
        y (fn [v] (+ (:y to) (* sy (- v (:y from)))))
        point (fn [p] (when p (-> p (update :x x) (update :y y))))
        {:keys [from-id to-id]} (:data c)]
    (-> c
        (update :data (fn [d]
                        (cond-> d
                          (and (nil? from-id) (:from-pos d)) (update :from-pos point)
                          (and (nil? to-id) (:to-pos d)) (update :to-pos point)
                          (seq (:points d)) (update :points #(mapv point %))
                          (seq (:edges d)) (update :edges (fn [es] (mapv (fn [e] (cond-> e (some? (:x e)) (update :x x) (some? (:y e)) (update :y y))) es))))))
        (update-in [:data :rect] (fn [r] (when r (let [r (assoc r :x (x (:x r)) :y (y (:y r)))] (assoc r :width (* sx (:width r)) :height (* sy (:height r))))))))))

;; A shape's text sets its smallest size when resized from the left or top.
(defmethod content-min-size :shape [object] (render/shape-content-min object))

(defmulti adjust-resized
  "`resized` (an object after on-resize and rendering) adjusted by what
  surrounds it: `ctx` is the resize's {:objects :sel-rect :new-sel-rect}
  (when it has one) and `initial` the object as it started. Original: the
  parts of W9e that read the db (an actor's lifeline, Y7e)."
  (fn [_db resized _initial _ctx] (get-in resized [:data :object-type])))
(defmethod adjust-resized :default [_ resized _ _] resized)

(defn resized
  "`current` (an object) resized to `new-rect` and drawn again, as a resize
  leaves it (nil where its content doesn't fit, with its aspect locked);
  `object` is the object as the resize found it. Changes nothing: others'
  resizes are drawn with it (board.multiplayer.moves). Original: Y9e."
  [db current object new-rect & [prepare ctx]]
  (let [sized (-> (cond-> current prepare prepare)
                  (assoc-in [:data :rect] new-rect)
                  on-resize)
        ;; A shape resized from the left or top keeps room for its text; with
        ;; its aspect locked, it doesn't resize where the text won't fit (zUe).
        left-top? (and ctx (from-left-or-top? ctx))
        content-min (when left-top? (content-min-size sized))
        unfit? (and (:lock-aspect? ctx) (not (fits? new-rect content-min)))
        new-rect (if (:lock-aspect? ctx) new-rect (with-content-min new-rect content-min ctx))]
    (when-not unfit?
      (-> (assoc-in sized [:data :rect] new-rect)
          (render/render-object (placeholder/render-context db (:parent-id object)))
          (anchor-rendered new-rect ctx)
          (as-> r (adjust-resized db r object ctx))))))

(defn- resize-object
  "Original: Y9e."
  [db object new-rect & [prepare ctx]]
  (if-let [current (get-in db [:items (:parent-id object) :woc :items (:item-id object)])]
    (let [resized (resized db current object new-rect prepare ctx)]
      (if (or (nil? resized) (= resized current))
        db
        (-> (upd/update-object db resized)
            (object-add/sync-children resized :resizing? true)
            (reroute-connectors resized))))
    db))

(defn resize-objects-inplace
  "Grows (or with a negative delta shrinks) `objects` along `axis` (:width
  keeps the left edge, :height the top). Original: c$e."
  [db {:keys [axis delta objects]}]
  (reduce (fn [db object]
            (let [r (get-in object [:data :rect])]
              (resize-object db object (update r axis + delta) nil
                             {:horiz (if (= axis :width) :right :center) :vert (if (= axis :height) :bottom :center)})))
          db objects))

(flow/reg-event ::resize-objects-inplace resize-objects-inplace)

;; ---------------------------------------------------------------------------
;; Dragging a handle

(defn scale-rect
  "`r` (inside `from`) placed the same way inside `to`, on whole pixels (the
  corner rounded down, the size up)."
  [r from to]
  (let [sx (/ (:width to) (:width from)) sy (/ (:height to) (:height from))]
    {:x (js/Math.floor (+ (:x to) (* sx (- (:x r) (:x from)))))
     :y (js/Math.floor (+ (:y to) (* sy (- (:y r) (:y from)))))
     :width (js/Math.ceil (- (* sx (:width r)) 1e-9)) :height (js/Math.ceil (- (* sy (:height r)) 1e-9))}))

;; The objects being sized: those a handle drag resizes, or the placeholder
;; a placement tool sizes (and holds while it follows the pointer).
(defn set-resizing-object-ids
  "Original: Q9e."
  [db ids]
  (if (seq ids) (assoc db ::resizing-object-ids (set ids)) (dissoc db ::resizing-object-ids)))

(defn set-resizing-object
  "Original: R9e."
  [db object]
  (set-resizing-object-ids db (some-> (:item-id object) vector)))

(flow/reg-event ::set-resizing-object-ids set-resizing-object-ids)
(flow/reg-event ::set-resizing-object set-resizing-object)
(flow/reg-sub ::resizing-object-ids (fn [db] (::resizing-object-ids db)))

(flow/reg-sub ::resizing-objects
              ;; Original: T9e.
              (fn [db]
                (let [placeholder (placeholder/placeholder-object db)]
                  (seq (keep (fn [id]
                               (if (= id (:item-id placeholder))
                                 placeholder
                                 (some #(get-in db [:items % :woc :items id]) (keys (:items db)))))
                             (::resizing-object-ids db))))))

(flow/reg-sub ::resizing? (fn [db vk] (some? (info/resize-info db vk))))
;; Original: U9e.
(flow/reg-sub ::resizing-object? (fn [objects] (boolean (seq objects))) [::resizing-objects])

;; Picking a tool drops them. Original: the :board.resize.state/on-will-set-tool hook.
(hooks/add-hook :board.tool.state/on-will-set-tool ::on-will-set-tool
                (fn [db & _] (set-resizing-object-ids db nil)))
(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::resizing [::resizing-object?])

(defn resize-start
  "Starts resizing `objects` by a handle (`horiz`/`vert` of `sel-rect`),
  with the snap points around them. Original: j$e (and SNf's snap points)."
  [db {:keys [viewport-key objects start-pos] :as ctx}]
  ;; A resized group's objects (through nested groups) scale with it; a
  ;; frame's children stay put (h$e).
  (let [file-id (:file-id viewport-key)
        items (get-in db [:items file-id :woc :items])
        children (group-by #(get-in % [:data :parent-object-id]) (remove :deleted (vals items)))
        group? #(= :group (get-in % [:data :object-type]))
        leaves (fn leaves [o] (if (group? o) (mapcat leaves (get children (:item-id o))) [o]))
        nested (mapcat #(when (group? %) (leaves %)) objects)
        db (info/set-resize-info db viewport-key (assoc ctx :nested (vec nested) :prev-pos start-pos))]
    (info/update-resize-info db viewport-key assoc
                             :alignment-snap-points (vec (remove :center? (flow/sub db ::alignment/active-resize-snap-points viewport-key)))
                             :spacing-snap-points (vec (flow/sub db ::spacing/active-snap-points viewport-key)))))

(flow/reg-event ::resize-start resize-start)

(defn- keep-aspect
  "`r` (resized from `orig`) at `orig`'s aspect ratio: by an edge, that
  edge's side decides; by a corner, the side that changed relatively less.
  On whole pixels. Original: NZa with mZa."
  [r orig horiz vert {mw :width mh :height :or {mw 0 mh 0}}]
  (let [q (/ (:height orig) (:width orig))
        mw (if (pos? q) (max mw (/ mh q)) mw)
        whole (fn [{:keys [x y width]}]
                (let [w (js/Math.ceil width)] {:x (js/Math.floor x) :y (js/Math.floor y) :width w :height (js/Math.ceil (* w q))}))]
    (whole
     (cond
       (and (= :center horiz) (not= :center vert))
       (let [w (max mw (/ (:height r) q))]
         (assoc r :width w :x (- (+ (:x r) (/ (:width r) 2)) (/ w 2))))

       (and (= :center vert) (not= :center horiz))
       (let [w (max mw (:width r)) h (* w q)]
         (assoc r :width w :height h :y (- (+ (:y r) (/ (:height r) 2)) (/ h 2))))

       :else
       (let [w (max mw (:width r)) h (max mh (:height r))
             by-width? (cond (= h mh) false (= w mw) true
                             :else (< (/ (:width r) (:width orig)) (/ (:height r) (:height orig))))]
         (align {:width (if by-width? w (max mw (/ h q))) :height (if by-width? (* w q) h)}
                orig (opposite horiz) (opposite vert)))))))

(defn resized-rect
  "`rect` with the edges `horiz`/`vert` moved by `delta`; with a
  :snap-distance the moved edges snap to the snap points, else to the grid;
  :symmetric? (alt) moves the opposite edges too; :lock-aspect? keeps the
  aspect ratio. Original: V9e."
  [{:keys [rect horiz vert delta lock-aspect? min-size symmetric? snap-distance alignment-snap-points
           spacing-snap-points grid-size]}]
  (let [r (cond-> rect
            (= :right horiz) (update :width + (:x delta))
            (= :left horiz) (update :width - (:x delta))
            (= :bottom vert) (update :height + (:y delta))
            (= :top vert) (update :height - (:y delta)))
        r (align (-> r (update :width max (:width min-size 0)) (update :height max (:height min-size 0)))
                 rect (opposite horiz) (opposite vert))
        snap (fn [axis v] (guides/snap-coordinate axis v snap-distance alignment-snap-points spacing-snap-points grid-size))
        r (if snap-distance
            (let [right (+ (:x r) (:width r)) bottom (+ (:y r) (:height r))]
              (cond-> r
                (= :left horiz) (as-> r (let [x (snap :x (:x r))] (assoc r :x x :width (+ (:width r) (- (:x r) x)))))
                (= :right horiz) (assoc :width (- (snap :x right) (:x r)))
                (= :top vert) (as-> r (let [y (snap :y (:y r))] (assoc r :y y :height (+ (:height r) (- (:y r) y)))))
                (= :bottom vert) (assoc :height (- (snap :y bottom) (:y r)))))
            r)
        ;; (Snapping may have moved an edge back into the other.)
        r (align (-> r (update :width max (:width min-size 0)) (update :height max (:height min-size 0)))
                 rect (opposite horiz) (opposite vert))
        r (if symmetric?
            (align (-> r
                       (assoc :width (- (* 2 (:width r)) (:width rect)) :height (- (* 2 (:height r)) (:height rect)))
                       (update :width max 0) (update :height max 0))
                   rect :center :center)
            r)
        locked (when (and lock-aspect? (pos? (:width rect)) (pos? (:height rect)))
                 (keep-aspect r rect (if symmetric? :center horiz) (if symmetric? :center vert) min-size))]
    (if (rect/rect? locked) locked r)))

(defn resize-to
  "Resizes the objects of the resize in viewport `vk` for board point `pos`
  (the last one when nil); with :lock-aspect? (shift held), or when every
  object keeps its aspect, the selection keeps its aspect ratio; with
  :symmetric? (alt) it resizes about its centre; with :snap? its moved edges
  snap. Original: a$e/VVd."
  [db vk pos & {shift? :lock-aspect? :keys [symmetric? snap?]}]
  (if-let [{:keys [objects nested sel-rect horiz vert start-pos prev-pos alignment-snap-points spacing-snap-points]
            :as resize-info} (info/resize-info db vk)]
    (let [pos (or pos prev-pos)
          min-size (reduce (fn [m o]
                             (let [s (min-size o)]
                               {:width (max (:width m) (:width s 0)) :height (max (:height m) (:height s 0))}))
                           {:width 0 :height 0} objects)
          new-sel (resized-rect (cond-> {:rect sel-rect :horiz horiz :vert vert
                                         :delta {:x (- (:x pos) (:x start-pos)) :y (- (:y pos) (:y start-pos))}
                                         :lock-aspect? (or shift? (every? lock-aspect? objects))
                                         :min-size min-size :symmetric? symmetric?}
                                  snap? (assoc :snap-distance (flow/sub db ::guides-state/snap-distance vk)
                                               :alignment-snap-points alignment-snap-points
                                               :spacing-snap-points spacing-snap-points
                                               :grid-size (flow/sub db :board.grid.state/grid-size vk))))
          db' (-> (info/set-resize-info db vk (assoc resize-info :prev-pos pos :lock-aspect? shift?
                                                     :symmetric? symmetric? :new-sel-rect new-sel))
                  (set-resizing-object-ids (map :item-id objects))
                  ;; Shared as it goes, for the others to draw (board.multiplayer.moves).
                  (mp/resize-update! {:ids (into [] (comp (remove #(= :connector (get-in % [:data :object-type])))
                                                          (map (comp str :item-id)))
                                                 objects)
                                      :from sel-rect :to new-sel :horiz horiz :vert vert
                                      :symmetric? (boolean symmetric?) :lock-aspect? (boolean (or shift? (every? lock-aspect? objects)))}))]
      (if (= pos start-pos)
        db
        (reduce (fn [db object]
                  (if (= :connector (get-in object [:data :object-type]))
                    (let [scaled (scale-connector object sel-rect new-sel)]
                      ;; (From the object as the resize started, not as the last step left it.)
                      (resize-object db object (get-in scaled [:data :rect]) (fn [_] scaled)))
                    (resize-object db object (scale-rect (get-in object [:data :rect]) sel-rect new-sel) nil
                                   {:objects objects :sel-rect sel-rect :new-sel-rect new-sel
                                    :horiz horiz :vert vert :symmetric? symmetric?
                                    :lock-aspect? (or shift? (every? lock-aspect? objects))})))
                ;; (Children last: a group then fits around them.)
                db' (concat objects nested))))
    db))

(defn resize-finish
  "Ends the resize: each resized object (and its children) joins the object
  it now lies in. Original: g$e."
  [db vk]
  (if-let [{:keys [objects]} (info/resize-info db vk)]
    (let [file-id (:file-id vk)
          db (reduce (fn [db o]
                       (let [items (get-in db [:items file-id :woc :items])
                             ids (cons (:item-id o)
                                       (keep (fn [[id c]] (when (and (not (:deleted c))
                                                                     (= (:item-id o) (get-in c [:data :parent-object-id])))
                                                            id))
                                             items))]
                         (reduce #(object-add/sync-parent %1 file-id [%2]) db ids)))
                     db (remove group/auto-group-drag-only? objects))]
      (-> (info/clear-resize-info db vk)
          (set-resizing-object-ids nil)
          (mp/resize-end!)
          (undo/reg-checkpoint :operation :undo/resize)))
    db))

(flow/reg-event ::resize-finish resize-finish)

(defn resize-cancel
  "Puts the objects back. Original: $Vd."
  [db vk]
  (if-let [{:keys [objects nested]} (info/resize-info db vk)]
    (-> (reduce (fn [db o] (reroute-connectors (upd/update-object db o) o)) db (concat objects nested))
        (info/clear-resize-info vk)
        (set-resizing-object-ids nil)
        (mp/resize-end!))
    db))

(flow/reg-event ::resize-cancel resize-cancel)

(defmulti can-autosize?
  "Whether an object can size itself to its content again. Original: F2."
  (fn [object] (get-in object [:data :object-type])))
(defmethod can-autosize? :default [_] false)
(doseq [t [:text :mindmap :w-annotation :simple-note :w-tabs :task :w-group :w-tooltip :sd-actor]]
  (defmethod can-autosize? t [_] true))

(defn autosize
  "`object` sized to its content again. Original: Xwb with true."
  [object ctx]
  (render/render-object (assoc-in object [:data :autosize] true) ctx))
