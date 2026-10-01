(ns board.object.model.default-style
  "Which parts of an object make up its saved default style, and applying a
  saved style to a new object. Original: board.object.model.default-style
  (AGb, DGb, Fz, O0d; main.js:431797-431830) and EGb/CGb (main.js:195946-195959).")

(defn- object-type [object] (get-in object [:data :object-type]))

(defmulti supports-rtf?
  "Whether the object's text has marks. Original: Dz (board.text.model)."
  object-type)
(defmethod supports-rtf? :default [_] false)
(doseq [t [:connector :image :text :link :icon :mindmap :fresh-table :w-annotation :w-icon :stack :simple-note :w-tabs
           :shape :w-group :w-slider]]
  (defmethod supports-rtf? t [_] true))

(defn- base-keys
  "Original: CGb."
  [object]
  (cond-> #{:style :rect} (supports-rtf? object) (conj :marks)))

(defmulti supported-data-keys
  "The data keys a saved default style keeps. Original: Fz."
  object-type)
(defmethod supported-data-keys :default [object] (base-keys object))
(defmethod supported-data-keys :frame [_] #{:keyboard :orientation :style :status-bar :rect})
(defmethod supported-data-keys :connector [_] #{:to-endpoint :style :from-endpoint})
(defmethod supported-data-keys :mindmap [_] #{:icon-placement :size :style :marks})
(defmethod supported-data-keys :simple-note [object] (conj (base-keys object) :autosize))
(defmethod supported-data-keys :shape [object] (conj (base-keys object) :angle))
(defmethod supported-data-keys :stack [object] (conj (base-keys object) :size))

(defmulti ignored-style-attributes
  "Style keys a saved style doesn't carry over. Original: DGb."
  object-type)
(defmethod ignored-style-attributes :default [_] #{})
(defmethod ignored-style-attributes :mindmap [_] #{:color :deco})
(defmethod ignored-style-attributes :simple-note [_] #{:deco})

(defmulti style-key
  "Which saved default style an object's style updates. Original: PU."
  object-type)
(defmethod style-key :default [object] (object-type object))
(defmethod style-key :freehand [object] [:freehand (get-in object [:data :style :type])])
(defmethod style-key :shape [object] [:shape (get-in object [:data :shape-type])])
(defmethod style-key :frame [object] [:frame (get-in object [:data :frame-type])])

(defmulti default-style-lookup-keys
  "Where a new object looks for its saved style. Original: AGb."
  object-type)
(defmethod default-style-lookup-keys :default [object] [(style-key object)])

(defmulti default-style-data
  "The part of `object`'s data saved as its kind's default. Original: O0d."
  object-type)
(defmethod default-style-data :default [object]
  (select-keys (:data object) (supported-data-keys object)))

(defn saved-style
  "`object`'s saved default style among `default-styles`. Original: BGb."
  [default-styles object]
  (some #(get default-styles %) (default-style-lookup-keys object)))

(defn apply-default-style
  "`object` with saved style `saved` applied. Original: EGb.
  TODO(port): bold/italic style attributes to marks (vGb) and the saved
  marks applied to the text (tGb)."
  [object saved]
  (let [ks (supported-data-keys object)
        ignored (ignored-style-attributes object)]
    (cond-> (update object :data merge (select-keys saved (disj ks :style)))
      (contains? ks :style) (update-in [:data :style] merge (apply dissoc (:style saved) ignored)))))
