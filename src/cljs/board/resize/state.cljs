(ns board.resize.state
  "Resizing objects. Original: board.resize.state (resize-objects-inplace
  c$e, Y9e; main.js:232855-232898).
  TODO(port): aspect locking, the original's minimum sizes, text objects'
  font scaling, children of frames and groups following, per-type resize
  rules (M9e, W9e)."
  (:require [board.connector.model :as connector]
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
  "`r` (inside `from`) placed the same way inside `to`."
  [r from to]
  (let [sx (/ (:width to) (:width from)) sy (/ (:height to) (:height from))]
    {:x (+ (:x to) (* sx (- (:x r) (:x from)))) :y (+ (:y to) (* sy (- (:y r) (:y from))))
     :width (* sx (:width r)) :height (* sy (:height r))}))

(flow/reg-sub ::resizing?
              ;; Original: part of :board.pointer.state.busy/pointer-busy?.
              (fn [db vk] (some? (get-in db [::root (:viewport-id vk)]))))

(defn resize-start
  "Original: j$e.
  TODO(port): alignment and spacing snap points (guides), shift locking the
  aspect, alt resizing symmetrically (resize-objects)."
  [db {:keys [viewport-key] :as ctx}]
  (assoc-in db [::root (:viewport-id viewport-key)] ctx))

(flow/reg-event ::resize-start resize-start)

(defn resize-to
  "Resizes the objects of the resize in viewport `vk` for board point `pos`."
  [db vk pos grid]
  (if-let [{:keys [objects sel-rect horiz vert start-pos]} (get-in db [::root (:viewport-id vk)])]
    (let [delta {:x (- (:x pos) (:x start-pos)) :y (- (:y pos) (:y start-pos))}
          new-sel (resized-sel-rect sel-rect horiz vert delta grid)]
      (reduce (fn [db object]
                (resize-object db object (scale-rect (get-in object [:data :rect]) sel-rect new-sel)))
              db objects))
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
  (if-let [{:keys [objects]} (get-in db [::root (:viewport-id vk)])]
    (-> (reduce (fn [db o] (resize-object db o (get-in o [:data :rect]))) db objects)
        (update ::root dissoc (:viewport-id vk)))
    db))

(flow/reg-event ::resize-cancel resize-cancel)
