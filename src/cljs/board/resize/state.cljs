(ns board.resize.state
  "Resizing objects. Original: board.resize.state (resize-objects-inplace
  c$e, Y9e; main.js:232855-232898).
  Aspect locking (lock-aspect?), minimum sizes (min-size) and nested
  objects scaling with their parent follow the original.
  TODO(port): text objects' font scaling and the remaining per-type resize
  rules (M9e, W9e)."
  (:require [board.connector.model :as connector]
            [board.pointer.state.busy]
            [board.freehand.model :as freehand]
            [board.object.state.move :as move]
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
;; TODO(port): attachments showing an image or video (xF) lock too.
(doseq [t [:image :icon :w-icon]]
  (defmethod lock-aspect? t [_] true))

(defmulti min-size
  "The smallest an object resizes to. Original: ux."
  (fn [object] (get-in object [:data :object-type])))
(defmethod min-size :default [_] nil)
(defmethod min-size :simple-note [_] {:width 48 :height 48})

(defn- reroute-connectors
  "Re-routes the connectors attached to resized `object`. Original: O9e."
  [db {:keys [parent-id item-id]}]
  (let [items (get-in db [:items parent-id :woc :items])
        theme (flow/sub db :theme.state/theme parent-id)]
    (reduce (fn [db [_ c]]
              (if (and (= :connector (get-in c [:data :object-type])) (not (:deleted c))
                       (connector/attached? c item-id))
                (let [routed (connector/reroute c #(get-in db [:items parent-id :woc :items %]) theme)]
                  (if (= routed c) db (upd/update-object db routed)))
                db))
            db items)))

(defn- resize-object
  "Original: Y9e."
  [db object new-rect]
  (if-let [current (get-in db [:items (:parent-id object) :woc :items (:item-id object)])]
    (let [resized (-> current
                      (assoc-in [:data :rect] new-rect)
                      on-resize
                      (render/render-object (placeholder/render-context db (:parent-id object))))]
      (if (= resized current) db (reroute-connectors (upd/update-object db resized) resized)))
    db))

(defn resize-objects-inplace
  "Grows (or with a negative delta shrinks) `objects` along `axis` (:width
  keeps the left edge, :height the top). Original: c$e."
  [db {:keys [axis delta objects]}]
  (reduce (fn [db object]
            (let [r (get-in object [:data :rect])]
              (resize-object db object (update r axis + delta))))
          db objects))

(flow/reg-event ::resize-objects-inplace resize-objects-inplace)

;; ---------------------------------------------------------------------------
;; Dragging a handle

(defn- resized-sel-rect
  "`sel-rect` with the edges `horiz`/`vert` names moved by `delta`, the moved
  edges snapped to the grid, at least one grid step wide and tall."
  [{:keys [x y width height]} horiz vert {dx :x dy :y} grid]
  (let [snap #(* grid (js/Math.round (/ % grid)))
        right (+ x width) bottom (+ y height)
        [l r] (case horiz
                :left [(min (snap (+ x dx)) (- right grid)) right]
                :right [x (max (snap (+ right dx)) (+ x grid))]
                [x right])
        [t b] (case vert
                :top [(min (snap (+ y dy)) (- bottom grid)) bottom]
                :bottom [y (max (snap (+ bottom dy)) (+ y grid))]
                [y bottom])]
    {:x l :y t :width (- r l) :height (- b t)}))

(defn- scale-rect
  "`r` (inside `from`) placed the same way inside `to`, on whole pixels (the
  corner rounded down, the size up)."
  [r from to]
  (let [sx (/ (:width to) (:width from)) sy (/ (:height to) (:height from))]
    {:x (js/Math.floor (+ (:x to) (* sx (- (:x r) (:x from)))))
     :y (js/Math.floor (+ (:y to) (* sy (- (:y r) (:y from)))))
     :width (js/Math.ceil (- (* sx (:width r)) 1e-9)) :height (js/Math.ceil (- (* sy (:height r)) 1e-9))}))

(flow/reg-sub ::resizing?
              ;; Original: part of :board.pointer.state.busy/pointer-busy?.
              (fn [db vk] (some? (get-in db [::root (:viewport-id vk)]))))

;; Original: U9e.
(flow/reg-sub ::resizing-object? (fn [db] (boolean (seq (::root db)))))
(flow/reg-multi-sub-input :board.pointer.state.busy/busy-operations ::resizing [::resizing-object?])

(defn resize-start
  "Original: j$e.
  TODO(port): alignment and spacing snap points (guides), shift locking the
  aspect, alt resizing symmetrically (resize-objects)."
  [db {:keys [viewport-key objects] :as ctx}]
  ;; Objects nested in the resized ones (a group's) scale with them.
  (let [file-id (:file-id viewport-key)
        nested (keep #(get-in db [:items file-id :woc :items %])
                     (move/descendant-ids db file-id (map :item-id objects)))]
    (assoc-in db [::root (:viewport-id viewport-key)] (assoc ctx :nested (vec nested)))))

(flow/reg-event ::resize-start resize-start)

(defn- align-to
  "`r`'s size placed against `orig` on the sides `horiz`/`vert` don't move."
  [{:keys [width height]} orig horiz vert]
  {:x (if (= :left horiz) (- (+ (:x orig) (:width orig)) width) (:x orig))
   :y (if (= :top vert) (- (+ (:y orig) (:height orig)) height) (:y orig))
   :width width :height height})

(defn- keep-aspect
  "`r` (resized from `orig`) at `orig`'s aspect ratio: by a corner, the side
  that changed relatively less decides; by an edge, that edge's side.
  Original: NZa."
  [r orig horiz vert {mw :width mh :height :or {mw 0 mh 0}}]
  (let [q (/ (:height orig) (:width orig))
        mw (if (pos? q) (max mw (/ mh q)) mw)
        ;; Whole pixels: the width rounded up, the height following it. Original: mZa.
        whole (fn [{:keys [x y width]}]
                (let [w (js/Math.ceil width)] {:x (js/Math.floor x) :y (js/Math.floor y) :width w :height (js/Math.ceil (* w q))}))]
    (whole
     (cond
      (nil? horiz) (let [h (max mh (:height r)) w (max mw (/ h q))]
                     (assoc r :width w :x (- (+ (:x orig) (/ (:width orig) 2)) (/ w 2)) :height (* w q)))
      (nil? vert) (let [w (max mw (:width r)) h (* w q)]
                    (assoc r :width w :height h :y (- (+ (:y orig) (/ (:height orig) 2)) (/ h 2))))
      :else (let [w (max mw (:width r)) h (max mh (:height r))
                  by-width? (cond (= h mh) false (= w mw) true
                                  :else (< (/ (:width r) (:width orig)) (/ (:height r) (:height orig))))]
              (align-to {:width (if by-width? w (max mw (/ h q))) :height (if by-width? (* w q) h)} orig horiz vert))))))

(defn resize-to
  "Resizes the objects of the resize in viewport `vk` for board point `pos`;
  with :lock-aspect? (shift held), or when every object keeps its aspect,
  the selection keeps its aspect ratio."
  [db vk pos grid & {shift? :lock-aspect?}]
  (if-let [{:keys [objects nested sel-rect horiz vert start-pos]} (get-in db [::root (:viewport-id vk)])]
    (let [delta {:x (- (:x pos) (:x start-pos)) :y (- (:y pos) (:y start-pos))}
          new-sel (resized-sel-rect sel-rect horiz vert delta grid)
          locked? (or shift? (every? lock-aspect? objects))
          new-sel (if (and locked? (pos? (:width sel-rect)) (pos? (:height sel-rect)))
                    (keep-aspect new-sel sel-rect horiz vert (when (= 1 (count objects)) (min-size (first objects))))
                    new-sel)]
      (reduce (fn [db object]
                (resize-object db object (scale-rect (get-in object [:data :rect]) sel-rect new-sel)))
              ;; (Children last: a group then fits around them.)
              db (concat objects nested)))
    db))

(defn resize-finish
  "Original: g$e."
  [db vk]
  (if (get-in db [::root (:viewport-id vk)])
    (-> (update db ::root dissoc (:viewport-id vk))
        (undo/reg-checkpoint :operation :undo/resize))
    db))

(flow/reg-event ::resize-finish resize-finish)

(defn resize-cancel
  "Puts the objects back. Original: $Vd."
  [db vk]
  (if-let [{:keys [objects nested]} (get-in db [::root (:viewport-id vk)])]
    (-> (reduce (fn [db o] (reroute-connectors (upd/update-object db o) o)) db (concat objects nested))
        (update ::root dissoc (:viewport-id vk)))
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
