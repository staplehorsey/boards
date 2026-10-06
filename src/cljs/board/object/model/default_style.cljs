(ns board.object.model.default-style
  "Which parts of an object make up its saved default style, and applying a
  saved style to a new object. Original: board.object.model.default-style
  (AGb, DGb, Fz, O0d; main.js:431797-431830) and EGb/CGb (main.js:195946-195959)."
  (:require [editor.core.model.nodes :as nodes]))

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
(defmethod supported-data-keys :w-annotation [object] (conj (base-keys object) :annotation-number?))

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

(def ^:private style-marks
  "The style attribute standing for a mark in objects without rich text.
  Original: rGb."
  {:b [:font-weight :bold] :i [:font-style :italic]})

(defn set-text-mark
  "`object` with all its text marked `mark` (or, with `on?` false, not):
  marks on the text of rich text objects (qGb), a style attribute on others.
  Original: sGb."
  [object mark on?]
  (if (supports-rtf? object)
    (-> object
        (update-in [:data :content]
                   (fn [content]
                     (into {} (map (fn [[id block]] [id (update block :content #(nodes/set-mark (or % []) 0 nil mark on?))]))
                           content)))
        (update-in [:data :marks] #(if on? (conj (set %) mark) (disj (set %) mark))))
    (if-let [[k v] (style-marks mark)]
      (assoc-in object [:data :style k] (when on? v))
      object)))

(defn- style->marks
  "Bold and italic style attributes as marks on the text. Original: vGb."
  [object]
  (let [{:keys [font-weight font-style]} (get-in object [:data :style])]
    (-> object
        (cond-> (= :bold font-weight) (set-text-mark :b true)
                (= :italic font-style) (set-text-mark :i true))
        (update-in [:data :style] dissoc :font-weight :font-style))))

(defn apply-default-style
  "`object` with saved style `saved` applied: its style, then its marks on
  the text. Original: EGb."
  [object saved]
  (let [ks (supported-data-keys object)
        ignored (ignored-style-attributes object)
        o (cond-> (update object :data merge (select-keys saved (disj ks :style :marks)))
            (contains? ks :style) (update-in [:data :style] merge (apply dissoc (:style saved) ignored)))
        o (cond-> o (supports-rtf? o) style->marks)]
    (reduce #(set-text-mark %1 %2 true) o (:marks saved))))
