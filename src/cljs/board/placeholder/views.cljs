(ns board.placeholder.views
  "Chrome drawn over the canvas for the placeholder of the active placement
  tool: its size under its bottom right corner. Original:
  board.placeholder.views (EMg, placeholder-resize-info* DMg,
  show-placeholder-resizing-info? Qbn; main.js:308946, 489970-489990) with
  the size label (XNf/WNf, main.js:238386, 459059)."
  (:require [board.input.state]
            [board.placeholder.state :as state]
            [board.viewport.state]
            [geom.rect :as rect]
            [uni.flow :refer [<sub]]))

(defmulti show-placeholder-resizing-info?
  "Whether the placeholder shows its size. Original: Qbn."
  (fn [object] (get-in object [:data :object-type])))
(defmethod show-placeholder-resizing-info? :default [_] true)
(doseq [t [:mindmap :connector :task :note :freehand :text]]
  (defmethod show-placeholder-resizing-info? t [_] false))

(defn- label-inside?
  "Text objects and wireframe icons not being edited keep the label inside
  their bottom edge. Original: in WNf (ZEc, OFb)."
  [vk objects]
  (when-let [o (when (= 1 (count objects)) (first objects))]
    (and (#{:text :w-icon} (get-in o [:data :object-type]))
         (<sub :board.input.state/is-input-object-id? (:item-id o) vk))))

(defn size-label
  "`text` under the bottom right corner of `r`, in board coordinates.
  Original: WNf."
  [{:keys [viewport-key rect objects]} text]
  (let [zoom (<sub :board.viewport.state/zoom viewport-key)
        {:keys [x y width height]} rect]
    [:text {:pointer-events :none :x (- (+ x width) (* 8 zoom))
            :y (if (label-inside? viewport-key objects) (- y (* 8 zoom)) (+ y height (* 16 zoom)))
            :text-anchor "end" :font-family "Dinsical, system-ui, sans-serif" :font-size (* 12 zoom)
            :font-weight 500 :fill "oklch(62% 0.212526 301)"}
     text]))

(defn size-info
  "The objects' size. Original: XNf."
  [{:keys [viewport-key rect objects]}]
  (when-let [r (some->> (seq objects) (map #(get-in % [:data :rect])) rect/bounding-rect)]
    [size-label {:viewport-key viewport-key :rect rect :objects objects}
     (str (js/Math.round (:width r)) " x " (js/Math.round (:height r)))]))

(defmulti resize-info-text
  "What the placeholder says instead of its size, if anything: a table, its
  rows and columns. Original: DMg's table method."
  (fn [object] (get-in object [:data :object-type])))
(defmethod resize-info-text :default [_] nil)

(defn- resize-info
  "Original: placeholder-resize-info* (DMg)."
  [object vk]
  (when (show-placeholder-resizing-info? object)
    (let [opts {:viewport-key vk :rect (get-in object [:data :rect]) :objects [object]}]
      (if-let [text (resize-info-text object)]
        [size-label opts text]
        [size-info opts]))))

(defmulti show-placeholder-selection-outline?
  "Whether the placeholder shows a selection outline: text and sequence
  diagrams do. Original: Kbn."
  (fn [object] (get-in object [:data :object-type])))
(defmethod show-placeholder-selection-outline? :default [_] false)
(doseq [t [:text :sequence-diagram]]
  (defmethod show-placeholder-selection-outline? t [_] true))

(defmulti placeholder-selection-outline*
  "The placeholder's selection outline, the selection's own (wMg; its
  methods are added by board.movable.views.selection). Original: CMg."
  (fn [object _vk] (get-in object [:data :object-type])))
(defmethod placeholder-selection-outline* :default [_ _] nil)

(defn placeholder-chrome
  "Original: EMg."
  [vk]
  (when-let [object (<sub ::state/visible-placeholder-object-in vk)]
    [:<>
     (when (show-placeholder-selection-outline? object)
       (placeholder-selection-outline* object vk))
     [resize-info object vk]]))
