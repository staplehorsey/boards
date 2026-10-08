(ns board.clipboard.apps.table
  "The tables the converters of other apps' clipboards make: a :fresh-table object and the items it
  shows (a head with the widths of its columns and a row for each row, with the cells of the row), and
  the cell the text and style of one make. The object has the rect it was drawn in; it is drawn to the
  rows' heights when it is pasted (board.clipboard.state). Original: vzf, gZf, eZf, dZf (main.js:258130,
  264656-264690)."
  (:require [board.clipboard.apps.palette :as palette]
            [board.clipboard.data :as data]
            [board.movable.state.add :as movable-add]
            [board.table.model :as model]
            [clojure.string :as str]
            [editor.core.model.html :as html]
            [uni.core.str-index :as str-index]))

(defn blocks-of
  "The blocks (as the content of a cell) of the HTML `s`, nil when it holds none. Original: MUf."
  [s]
  (when (and (string? s) (seq s))
    (try
      (some-> (html/parse-blocks s) data/blocks->content not-empty)
      (catch :default _ nil))))

(defn- marks-of
  "The marks the style of a cell says its text has, in the order they wrap it. Original: dZf."
  [{:keys [textBold textItalic textStrike textHighlight]}]
  (cond-> []
    textBold (conj :b)
    textItalic (conj :i)
    textStrike (conj :s)
    textHighlight (conj :highlight)))

(defn- wrapped
  "`blocks` with each piece of their text in the `marks`. Original: eZf."
  [blocks marks]
  (update-vals blocks
               (fn [block]
                 (update block :content
                         (fn [content]
                           (mapv (fn [piece]
                                   (reduce (fn [node m] (if (and (vector? node) (= m (first node))) node [m node])) piece marks))
                                 content))))))

(defn empty-blocks
  "The blocks of a cell without text: an empty paragraph."
  []
  {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content [""]}})

(defn cell
  "The cell of `blocks` (nil: an empty one) drawn as `style` says: {:textBold :textItalic :textStrike
  :textHighlight :textAlign :backgroundColor (a CSS color) :backgroundOpacity}. Original: gZf."
  [theme blocks {:keys [textAlign backgroundColor backgroundOpacity] :as style}]
  (let [marks (marks-of style)
        shown (when (and backgroundColor (not= 0 backgroundOpacity)) backgroundColor)
        color (when shown (:key (palette/match theme shown [:table-cell-bg])))
        align (get {"l" :left "left" :left "r" :right "right" :right "c" :center "center" :center "justify" :justify}
                   (some-> textAlign name str/lower-case))]
    (cond-> {:blocks (wrapped (or blocks (empty-blocks)) marks)}
      (seq marks) (assoc :marks (set marks))
      align (assoc :text-align align)
      color (assoc :color color :deco :fill))))

(def widths
  "How wide each of the columns `sizes` says is in a table `total` wide, see board.table.model/fitted-widths."
  model/fitted-widths)

(defn make
  "{:object :items} of a table in `rect` of board `file-id`: its columns `widths` wide, a row for each of
  `rows`, each cell what (`cell-fn` row row-index row-item-id column-index column-id) says, its head and
  table styled as `config` ({:head-style :table-style}) says. Original: vzf."
  [db file-id rect widths {:keys [head-style table-style]} rows cell-fn]
  (let [col-ids (model/new-ids (count widths))
        row-ids (model/new-ids (count rows))
        heights (vec (repeat (count rows) model/cell-height))
        [xs _] (model/positions widths)
        [ys _] (model/positions heights)
        object (-> (movable-add/new-unstyled-object db {:type :fresh-table} file-id)
                   (update :data dissoc :adding?)
                   (update :data assoc :content nil
                           ;; A table lies on whole units of the board, at the top left.
                           :rect (cond-> rect (number? (:x rect)) (update :x js/Math.floor) (number? (:y rect)) (update :y js/Math.floor))
                           :cols (zipmap col-ids (map (fn [x w] {:x x :width w}) xs widths))
                           :rows (zipmap row-ids (map (fn [y h] {:y y :height h}) ys heights))))
        row-index (zipmap row-ids (range))
        items (mapv (fn [item]
                      (case (:item-type item)
                        :tb-head (update item :data assoc :head-style head-style)
                        :tb-row (let [ri (row-index (:item-id item))]
                                  (assoc-in item [:data :cells]
                                            (into {} (map-indexed (fn [ci col-id] [col-id (cell-fn (nth rows ri) ri (:item-id item) ci col-id)]))
                                                  col-ids)))))
                    (model/new-items object file-id))]
    {:object object
     :items (cond-> items table-style (update 0 assoc-in [:data :table-style] table-style))}))
