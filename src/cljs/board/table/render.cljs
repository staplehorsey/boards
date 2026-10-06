(ns board.table.render
  "How a table object draws: its columns and rows with the cells between,
  each cell a box with its text, the header row in silver. The object keeps
  the cells' positions and gfx; its own gfx only places them, and the canvas
  draws them where :g.cells is. Original: the :fresh-table renderer (Haf,
  main.js:253440-253530) and the :g.cells tag (JMf, main.js:500935).
  TODO(port): the other head styles (header column, striped rows), cell
  fills and colors, icons in cells."
  (:require [board.canvas.draw :as canvas-draw]
            [board.object.render :as render]
            [board.table.model :as model]
            [board.text.layout :as layout]
            [board.wireframe.element.kit :as kit]
            [red.canvas.draw :as draw]))

(defn row-cells
  "The content blocks of the cell of row item `row` in column `col-id`."
  [row col-id]
  (get-in row [:data :cells col-id :blocks]))

(defn empty-blocks
  "The block of a cell with no text: one paragraph, named by its column."
  [col-id]
  {col-id {:tag :p :idx "12" :content []}})

(defn- laid-out-cell
  "The cell's text at the column's width: {:laid-out :lines :width :height}."
  [blocks col-width]
  (let [laid-out (render/lay-out {:data {:content blocks}} kit/font-size (- col-width (* 2 model/cell-padding-x)))
        lines (mapcat :lines laid-out)]
    {:laid-out laid-out :width (layout/text-width lines) :height (layout/lines-height lines)}))

(defn- header-cell? [data row-index]
  (and (not (:adding? data)) (zero? row-index)))

(defn- cell-gfx [theme color {:keys [laid-out]} width height]
  (let [[border-tok border] (kit/color-of theme :table-cell-outline-border color)
        [bg-tok bg] (kit/color-of theme :table-cell-outline-bg color)]
    [:g.cell
     [:g
      [:rect {:x -2 :y -2 :width (+ width 4) :height (+ height 4) :data-fill border-tok :fill border}]
      [:rect {:x 0 :y 0 :width width :height height :data-fill bg-tok :fill bg}]]
     (render/text-gfx laid-out model/cell-padding-y kit/font-size (constantly model/cell-padding-x)
                      (kit/color-of theme :text color))
     nil]))

(defn- placed-only
  "The table moved to its rect's position, its cells as they were."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])]
    (update object :data assoc
            :rect {:x x :y y :width width :height height}
            :gfx [:g {:transform (str "translate(" x " " y ")")} [:g.cells]])))

(defn- render-table [object {:keys [theme lookup]}]
  (let [{:keys [x y]} (get-in object [:data :rect])
        {:keys [cols rows head-id] :as data} (:data object)
        col-ids (model/ordered-ids cols :x)
        row-ids (model/ordered-ids rows :y)
        widths (mapv #(get-in cols [% :width]) col-ids)
        ;; Each row is as high as its tallest cell needs.
        texts (into {} (for [[ri row-id] (map-indexed vector row-ids)
                             [ci col-id] (map-indexed vector col-ids)
                             :let [row (when lookup (lookup row-id))]]
                         [[row-id col-id] (laid-out-cell (or (row-cells row col-id) (empty-blocks col-id)) (nth widths ci))]))
        heights (mapv (fn [row-id]
                        (max model/cell-height
                             (+ (* 2 model/cell-padding-y)
                                (reduce max 0 (map #(:height (texts [row-id %])) col-ids)))))
                      row-ids)
        [xs width] (model/positions widths)
        [ys height] (model/positions heights)
        cols' (zipmap col-ids (map (fn [cx w] {:x cx :width w}) xs widths))
        rows' (zipmap row-ids (map (fn [ry h] {:y ry :height h}) ys heights))
        cells (into {}
                    (for [[ri row-id] (map-indexed vector row-ids)
                          [ci col-id] (map-indexed vector col-ids)
                          :let [header? (header-cell? data ri)
                                color (if header? :silver :white)
                                text (texts [row-id col-id])
                                w (nth widths ci) h (nth heights ri)]]
                      [[row-id col-id]
                       (cond-> {:content-rect {:x model/cell-padding-x :y model/cell-padding-y
                                               :width (:width text) :height (:height text)}
                                :gfx (cell-gfx theme color text w h)
                                :hitboxes nil :ref-item-deps nil}
                         header? (assoc :z-index 2))]))]
    (-> object
        (update :data assoc
                :cols cols' :rows rows' :cells cells :head-id head-id
                :rect {:x x :y y :width width :height height}
                :gfx [:g {:transform (str "translate(" x " " y ")")} [:g.cells]]))))

(defmethod render/render-object :fresh-table [object ctx]
  ;; Without the board's items there is no text to lay out: a table that
  ;; has its cells is only moved.
  (if (and (nil? (:lookup ctx)) (seq (get-in object [:data :cells])))
    (placed-only object)
    (render-table object ctx)))

;; The canvas draws each cell at its column and row, those with a z-index
;; (the header) over the others. Original: JMf.
(defn- cells-tag [object]
  (fn [defs ctx _tag attrs _children]
    (let [{:keys [cols rows cells]} (:data object)
          forms (for [[[row-id col-id] cell] (sort-by (comp #(:z-index % 0) val) cells)]
                  [:g {:transform (str "translate(" (get-in cols [col-id :x]) " " (get-in rows [row-id :y]) ")")}
                   (:gfx cell)])]
      (draw/draw-children defs ctx attrs forms))))

(defmethod canvas-draw/object-tag-fns :fresh-table [object deps _flags _scale on-load]
  (assoc (canvas-draw/default-tag-fns object deps on-load) :g.cells (cells-tag object)))
