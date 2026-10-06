(ns board.table.render
  "How a table object draws: its columns and rows with the cells between,
  each cell a box with its text, the header row in silver. The object keeps
  the cells' positions and gfx; its own gfx only places them, and the canvas
  draws them where :g.cells is. A cell can have an icon beside its text (at
  its left or right; both sides of a centered text make room for it).
  Original: the :fresh-table renderer (Haf, main.js:253440-253530), the
  cells' paddings (gaf, haf) and the :g.cells tag (JMf, main.js:500935)."
  (:require [board.canvas.draw :as canvas-draw]
            [board.object.model.move :as move-model]
            [board.object.render :as render]
            [board.table.model :as model]
            [board.text.layout :as layout]
            [board.text.state :as text]
            [board.wireframe.element.kit :as kit]
            [red.canvas.draw :as draw]))

(def metrics
  "Font size, line height and the padding of a cell at each text size. The
  table has the four smallest. Original: the table's cell metrics (Haf)."
  {:xs {:font 13 :line 16 :px 8 :py 3}
   :s {:font 15 :line 20 :px 10 :py 5}
   :m {:font 18 :line 24 :px 12 :py 7}
   :l0 {:font 21 :line 28 :px 14 :py 9}})

(def sizes [:xs :s :m :l0])

(defn size-of [object] (get-in object [:data :style :font-size] :m))

(defn cell-metrics [object] (metrics (size-of object) (metrics :m)))

(defmethod text/supported-text-sizes :fresh-table [_] sizes)

(defn row-cells
  "The content blocks of the cell of row item `row` in column `col-id`."
  [row col-id]
  (get-in row [:data :cells col-id :blocks]))

(defn empty-blocks
  "The block of a cell with no text: one paragraph, named by its column."
  [col-id]
  {col-id {:tag :p :idx "12" :content []}})

(def ^:private icon-size 16)

(defn- paddings
  "[left right] padding of a cell's text: `px`, and the icon's room (its size and a gap of
  `px` + 1) on the side of its placement, on both sides when the text is centered.
  Original: gaf."
  [{:keys [px]} {:keys [icon-name icon-placement text-align]}]
  (let [room (if icon-name (+ icon-size px 1) 0)
        placement (or icon-placement :left)]
    [(+ px (if (or (= :left placement) (= :center text-align)) room 0))
     (+ px (if (or (= :right placement) (= :center text-align)) room 0))]))

(defn- laid-out-cell
  "The cell's text at the column's width: {:laid-out :lines :width :height}."
  [blocks col-width {:keys [font] :as metrics} cell]
  (let [[left right] (paddings metrics cell)
        laid-out (render/lay-out {:data {:content blocks}} font (- col-width left right))
        lines (mapcat :lines laid-out)]
    {:laid-out laid-out :width (layout/text-width lines) :height (layout/lines-height lines)}))

(defn head-style
  "The header's style of table `object`: {:deco :outline|:fill|:alt|:hide
  :color}. Original: WFc."
  [object lookup]
  (or (some-> lookup (#(% (get-in object [:data :head-id]))) :data :head-style) {:deco :outline}))

(defn table-style
  "The body's: {:deco :outline|:fill :color}."
  [object lookup]
  (some-> lookup (#(% (get-in object [:data :head-id]))) :data :table-style))

(defn- header-cell? [data head row-index]
  (and (not (:adding? data)) (not= :hide (:deco head)) (zero? row-index)))

(defn- cell-look
  "How a cell of the table draws: {:fill? :color :alt?}. The header is silver
  and the body white unless the table has a color of its own, and a cell may
  have both of its own. Original: hyc, fyc and uyc."
  [head table header? body-index {:keys [deco color]}]
  (let [hidden? (= :hide (:deco head))
        look (if header?
               {:fill? (not= :outline (:deco head)) :color (or (:color head) :silver)}
               {:fill? (= :fill (:deco table))
                :alt? (and (= :alt (:deco head)) (even? body-index))
                :color (or (when hidden? (:color head)) :white)})]
    (cond-> look
      deco (assoc :fill? (= :fill deco) :alt? false)
      color (assoc :color color))))

(defn- z-index
  "Cells over the others the more they stand out: filled and colored."
  [{:keys [fill? color]}]
  (+ (if fill? 1 0) (if (= :white color) 0 2)))

(defn- cell-icon
  "The cell's icon, vertically centered, beside the text or (with none) at the room kept for it;
  nil while the icon library hasn't loaded. Original: baf with Haf."
  [{:keys [icon-name icon-placement]} {:keys [px]} width height empty? text-color id]
  (when-let [match (render/match-icon icon-name icon-size :fill)]
    (let [room (+ icon-size px 1)
          gap (if empty? 0 (inc px))
          x (if (= :right (or icon-placement :left))
              (+ (- width px room) gap)
              (- (+ px room) icon-size gap))]
      (render/icon-gfx match {:x x :y (- (/ height 2) (/ icon-size 2)) :size icon-size :id id :color text-color}))))

(defn- cell-gfx [theme {:keys [fill? color alt?]} {:keys [laid-out] text-width :width} width height {:keys [font px py] :as metrics} cell icon-id]
  (let [align (:text-align cell)
        [pad-left pad-right] (paddings metrics cell)
        text-color (kit/color-of theme (if fill? :text-auto :text) color)
        [border-tok border] (kit/color-of theme (if fill? :table-cell-border :table-cell-outline-border) color)
        [bg-tok bg] (kit/color-of theme (cond fill? :table-cell-bg alt? :table-cell-outline-bg-alt :else :table-cell-outline-bg) color)]
    [:g.cell
     [:g
      [:rect {:x -2 :y -2 :width (+ width 4) :height (+ height 4) :data-fill border-tok :fill border}]
      [:rect {:x 0 :y 0 :width width :height height :data-fill bg-tok :fill bg}]]
     (render/text-gfx laid-out py font
                      (fn [line]
                        (case align
                          :center (+ pad-left (/ (- width pad-left pad-right (:width line 0)) 2))
                          :right (- width pad-right (:width line 0))
                          pad-left))
                      text-color)
     (cell-icon cell metrics width height (not (pos? text-width)) text-color icon-id)]))

(def ^:private min-column-width 30)

(defn- fit-widths
  "The column `widths` when the table is `target` wide: the last column
  takes the difference (the others give way once it is narrowest)."
  [widths target adding?]
  (let [n (count widths)
        natural (+ (* 2 model/margin) (reduce + widths) (* model/gap (dec n)))
        delta (- target natural)]
    (if (or adding? (not (number? target)) (zero? delta))
      widths
      (loop [i (dec n) delta delta widths widths]
        (if (or (neg? i) (zero? delta))
          widths
          (let [w (nth widths i)
                nw (max min-column-width (+ w delta))]
            (recur (dec i) (- delta (- nw w)) (assoc widths i nw))))))))

(defn placed-only
  "The table moved to its rect's position, its cells as they were."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])]
    (update object :data assoc
            :rect {:x x :y y :width width :height height}
            :gfx [:g {:transform (str "translate(" x " " y ")")} [:g.cells]])))

(defn- render-table [object {:keys [theme lookup]}]
  (let [{:keys [x y]} (get-in object [:data :rect])
        {:keys [cols rows head-id edit-cell content] :as data} (:data object)
        col-ids (model/ordered-ids cols :x)
        row-ids (model/ordered-ids rows :y)
        metrics (cell-metrics object)
        {:keys [px py line]} metrics
        head (head-style object lookup)
        table (table-style object lookup)
        widths (fit-widths (mapv #(get-in cols [% :width]) col-ids)
                           (get-in object [:data :rect :width]) (:adding? data))
        ;; Each row is as high as its tallest cell needs.
        texts (into {} (for [[ri row-id] (map-indexed vector row-ids)
                             [ci col-id] (map-indexed vector col-ids)
                             :let [row (when lookup (lookup row-id))]]
                         [[row-id col-id] (laid-out-cell (if (= [row-id col-id] edit-cell)
                                                           content
                                                           (or (row-cells row col-id) (empty-blocks col-id)))
                                                         (nth widths ci) metrics
                                                         (some-> row (get-in [:data :cells col-id])))]))
        heights (mapv (fn [row-id]
                        (max (+ (* 2 py) line)
                             (+ (* 2 py)
                                (reduce max 0 (map #(:height (texts [row-id %])) col-ids)))))
                      row-ids)
        [xs width] (model/positions widths)
        [ys height] (model/positions heights)
        cols' (zipmap col-ids (map (fn [cx w] {:x cx :width w}) xs widths))
        rows' (zipmap row-ids (map (fn [ry h] {:y ry :height h}) ys heights))
        cells (into {}
                    (for [[ri row-id] (map-indexed vector row-ids)
                          [ci col-id] (map-indexed vector col-ids)
                          :let [header? (header-cell? data head ri)
                                cell (when lookup (get-in (lookup row-id) [:data :cells col-id]))
                                look (cell-look head table header? (if (= :hide (:deco head)) ri (dec ri)) cell)
                                text (texts [row-id col-id])
                                w (nth widths ci) h (nth heights ri)]]
                      [[row-id col-id]
                       (cond-> {:content-rect {:x px :y py
                                               :width (:width text) :height (:height text)}
                                :gfx (cell-gfx theme look text w h metrics cell (str (:item-id object) "-" row-id "-" col-id))
                                :hitboxes nil :ref-item-deps nil}
                         ;; Only the edited row's cells keep these while it is edited.
                         (and edit-cell (not= row-id (first edit-cell))) (dissoc :hitboxes :ref-item-deps)
                         (pos? (z-index look)) (assoc :z-index (z-index look)))]))]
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
;; (the header) over the others. The text of the cell being edited is left to
;; the editor. Original: JMf.
(defn- cells-tag [object tag-fns]
  (fn [defs ctx _tag attrs _children]
    (let [{:keys [cols rows cells edit-cell]} (:data object)]
      (reduce (fn [defs [[row-id col-id :as k] cell]]
                (let [draw-content? (not= k edit-cell)
                      fns (assoc tag-fns :g.content
                                 (fn [defs ctx _ attrs children]
                                   (if draw-content? (draw/draw-children defs ctx attrs children) defs)))]
                  (draw/draw-children defs ctx (assoc attrs :tag-fns fns)
                                      [[:g {:transform (str "translate(" (get-in cols [col-id :x]) " " (get-in rows [row-id :y]) ")")}
                                        (:gfx cell)]])))
              defs (sort-by (comp #(:z-index % 0) val) cells)))))

(defmethod canvas-draw/object-tag-fns :fresh-table [object deps _flags _scale on-load]
  (let [fns (canvas-draw/default-tag-fns object deps on-load)]
    (assoc fns :g.cells (cells-tag object fns))))

;; Moving a table moves where its gfx places the cells.
(defmethod move-model/translate-object :fresh-table [object delta]
  (placed-only ((get-method move-model/translate-object :default) object delta)))
