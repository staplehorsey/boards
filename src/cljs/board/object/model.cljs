(ns board.object.model
  "Per-type facts about board objects. Original: board.object.model
  (main.js:430033-430110 and the type namespaces' methods)."
  (:require [geom.rect :as rect]))

(defn object-type "The type of an object. Original: Ww." [object] (get-in object [:data :object-type]))
(defn frame? "Whether the object is a frame (a section or device frame). Original: Yz." [object] (= :frame (object-type object)))
(defn connector? "Whether the object is a connector." [object] (= :connector (object-type object)))
(defn group? "Whether the object is a group." [object] (= :group (object-type object)))
(defn parent-id "The id of the object the object is in. Original: Ux." [object] (get-in object [:data :parent-object-id]))

(defmulti supports-text?
  "Whether the object has text to edit. Original: n1."
  (fn [object] (get-in object [:data :object-type])))
(defmethod supports-text? :default [_] true)
(doseq [t [:group :fresh-table :freehand :sequence-diagram :w-shape :w-divider :w-cross :w-lorem :w-overlay
           :w-toggle]]
  (defmethod supports-text? t [_] false))

(defmulti full-rect
  "The rect an object covers with its text (a frame's label, a connector's
  label). Original: full-rect (wJ)."
  (fn [object] (get-in object [:data :object-type])))
(defmethod full-rect :default [object]
  (let [r (get-in object [:data :rect])
        t (get-in object [:data :text-rect])]
    (when r (if (rect/rect? t) (rect/bounding-rect [r t]) r))))
(doseq [t [:text :shape :stack]]
  (defmethod full-rect t [object] (get-in object [:data :rect])))

(defn locked? "Original: nx." [object] (boolean (get-in object [:data :locked])))

(defn- swap-size
  "`r` with its width and height swapped about its centre. Original: bZa."
  [{:keys [x y width height] :as r}]
  (assoc r :width height :height width :x (- (+ x (/ width 2)) (/ height 2)) :y (- (+ y (/ height 2)) (/ width 2))))

(def ^:private ideal-size-types
  "Object types that keep an ideal size. Original: the supports-ideal-size?
  methods (Pwb) that are always true."
  #{:simple-note :shape :w-group :w-input :code :w-dropdown :w-button})

(defn fill-ideal-height
  "An object whose ideal size has no height (a fixed-height one) gets its
  rect's height there before turning. Original: GHc/DHc."
  [object]
  (let [ideal (get-in object [:data :ideal-size])]
    (if (and (not (:height ideal)) (ideal-size-types (get-in object [:data :object-type])))
      (update-in object [:data :ideal-size] merge {:height (get-in object [:data :rect :height])})
      object)))

(defn turned
  "`object` a quarter turn clockwise (back to 0 after 270). Original: Wwb."
  [object]
  (let [angle (get-in object [:data :angle] 0)]
    (cond-> (-> object
                (update-in [:data :rect] swap-size)
                (assoc-in [:data :angle] (if (<= 270 angle) 0 (+ 90 angle))))
      (get-in object [:data :ideal-size])
      (update-in [:data :ideal-size] (fn [{:keys [width height]}]
                                       (cond-> nil height (assoc :width height) width (assoc :height width)))))))
