(ns board.canvas.events
  "What a press or release on an object does, per object type. By default a
  press starts moving it (selecting it on the first movement, or on release
  when it didn't move), and a release on the only selected text object starts
  editing its text. Original: board.canvas.events on-mouse-down/on-mouse-up
  (eeh/neh, main.js:459168-459200) and their defaults $Of/aPf
  (main.js:238690-238716)."
  (:require [board.canvas.draw :as draw]
            [board.group.state :as group]
            [board.canvas.state :as canvas]
            [board.input.state :as input]
            [board.selection.state :as selection]
            [board.selection.views.multiselect :as multiselect]
            [board.state.access]
            [uni.flow :as flow]))

(defn- object-type [object] (get-in object [:data :object-type]))

(defmulti on-mouse-down
  "(on-mouse-down vk object event board-pos)"
  (fn [_vk object _e _pos] (object-type object)))

(defmulti on-mouse-up
  "(on-mouse-up vk object event board-pos)"
  (fn [_vk object _e _pos] (object-type object)))

(defmulti on-double-click
  "(on-double-click vk object event): by default selects what a double click
  on the object selects, one group further in. Original: reh."
  (fn [_vk object _e] (object-type object)))

(defmethod on-double-click :default [vk object ^js e]
  (flow/dispatch ::selection/select-object vk object :enter-group? true :direct? false)
  (.stopPropagation e))

;; A mind map node handles its own double clicks.
(defmethod on-double-click :mindmap [_ _ ^js e] (.stopPropagation e))

(defn- locked? [object] (boolean (get-in object [:data :locked])))
(defn- left-button? [^js e] (zero? (.-button e)))
(defn- plain-left-button?
  "Original: n1a."
  [^js e]
  (and (left-button? e) (not (.-ctrlKey e))))

(defn- editable-on-click?
  "Whether a click on `object` edits its text: it is the only selected object
  and has text. Original: ZOf.
  TODO(port): the hit must land in the text area (YOf) for some types."
  [db vk object]
  (and (flow/sub db ::selection/selected-only-object-id? vk (:item-id object))
       (draw/supports-rtf? object)))

(defn default-mouse-down
  "Original: $Of."
  [vk object ^js e pos]
  (when-not (= 1 (.-button e))
    (flow/dispatch ::canvas/save-mouse-down-context {:item-id (:item-id object) :pos pos})
    (when-not (.isPropagationStopped e)
      (let [db @flow/app-db]
        (when (and (= 2 (.-button e)) (not (flow/sub db ::selection/selected-object-id? vk (:item-id object))))
          ;; Inside a selected group or frame the selection stays; else its
          ;; nearest group is selected, or the object (hEc, jEc).
          (let [items (get-in db [:items (:file-id vk) :woc :items])
                selected (flow/sub db ::selection/selected-object-ids vk)
                ancestors (take-while some? (rest (iterate #(get items (get-in % [:data :parent-object-id])) object)))
                in-selected? (some #(and (#{:group :frame} (get-in % [:data :object-type])) (selected (:item-id %))) ancestors)]
            (when-not in-selected?
              (flow/dispatch ::selection/select-object vk
                             (or (get items (group/nearest-group-id items object)) object)))))
        (if-not (flow/sub db :board.state.access/readwrite? vk)
          (when (left-button? e)
            (flow/dispatch ::selection/select-object vk object :multiselect? (.-shiftKey e) :direct? false)
            (.stopPropagation e))
          (do (multiselect/start-object-move! object vk e)
              (when (and (plain-left-button? e) (editable-on-click? db vk object))
                (flow/dispatch-sync ::input/will-set-input-object-id (:item-id object) vk))))))))

(defn default-mouse-up
  "Original: aPf."
  [vk object ^js e pos]
  (if (locked? object)
    (let [{down-id :item-id down-pos :pos} (flow/sub @flow/app-db ::canvas/mouse-down-context)]
      (when (and (= (:item-id object) down-id) down-pos
                 (< (js/Math.abs (- (:x pos) (:x down-pos))) 4) (< (js/Math.abs (- (:y pos) (:y down-pos))) 4))
        (flow/dispatch ::selection/select-object vk object :multiselect? (.-shiftKey e) :direct? false)))
    (let [db @flow/app-db]
      (when (and (plain-left-button? e)
                 (flow/sub db ::input/will-set-input-object-id? (:item-id object) vk)
                 (editable-on-click? db vk object))
        (flow/dispatch ::input/set-input-object-id (:item-id object) vk :click-pos pos)))))

;; TODO(port): hitbox handlers (fPf/hPf, dPf) for objects with hitboxes.
(defmethod on-mouse-down :default [vk object e pos] (default-mouse-down vk object e pos))
(defmethod on-mouse-up :default [vk object e pos] (default-mouse-up vk object e pos))
