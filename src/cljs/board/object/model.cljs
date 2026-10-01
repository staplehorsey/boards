(ns board.object.model
  "Per-type facts about board objects. Original: board.object.model
  (main.js:430033-430110 and the type namespaces' methods).")

(defmulti supports-text?
  "Whether the object has text to edit. Original: n1."
  (fn [object] (get-in object [:data :object-type])))
(defmethod supports-text? :default [_] true)
(doseq [t [:group :fresh-table :freehand :sequence-diagram :w-shape :w-divider :w-cross :w-lorem :w-overlay
           :w-toggle]]
  (defmethod supports-text? t [_] false))

(defn locked? "Original: nx." [object] (boolean (get-in object [:data :locked])))
