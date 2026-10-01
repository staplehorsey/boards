(ns board.resize.state
  "Resizing objects. Original: board.resize.state (resize-objects-inplace
  c$e, Y9e; main.js:232855-232898).
  TODO(port): the resize handles (dragging any edge or corner, aspect
  locking, minimum sizes, text objects' font scaling, children of frames
  and groups following), per-type resize rules (M9e, W9e) and connectors
  re-routing to resized objects (O9e)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [uni.flow :as flow]))

(defmulti on-resize
  "The object after a resize to its new rect. Original: W9e."
  (fn [object] (get-in object [:data :object-type])))
(defmethod on-resize :default [object] object)
;; A resized shape keeps its new size as the size it was drawn at.
(defmethod on-resize :shape [object]
  (assoc-in object [:data :ideal-size] (select-keys (get-in object [:data :rect]) [:width :height])))

(defn- resize-object
  "Original: Y9e."
  [db object new-rect]
  (if-let [current (get-in db [:items (:parent-id object) :woc :items (:item-id object)])]
    (let [resized (-> current
                      (assoc-in [:data :rect] new-rect)
                      on-resize
                      (render/render-object (placeholder/render-context db (:parent-id object))))]
      (if (= resized current) db (upd/update-object db resized)))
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
