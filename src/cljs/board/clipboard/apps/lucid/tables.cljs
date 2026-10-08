(ns board.clipboard.apps.lucid.tables
  "The tables Lucidchart's blocks make: a table block (its cells' text, fills and the banding of its rows
  or columns), a notation table (an entity's fields, a class's attributes), a legend, a timeline and the
  grids the generated charts are (a matrix, a row of dates). Every one is a table of the board with its
  columns as wide as the block says, its cells' text as the block says it.
  Original: nLf with lLf, hSf with eSf and URf, XLf with VLf, WLf and OLf, JLf, ELf and yLf (main.js:
  261753-261982, 263045-263205)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.lucid.common :as common :refer [visible-color]]
            [board.clipboard.apps.lucid.geometry :as geometry]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.text :as text]
            [board.clipboard.apps.palette :as palette]
            [board.clipboard.apps.table :as table]
            [board.object.render :as render]
            [board.table.render :as table-render]
            [board.text.state :as text-state]
            [clojure.string :as str]))

(def ^:private config
  {:head-style {:deco :hide :color :white} :table-style {:deco :outline}})

(defn- bolded
  "`blocks` with every piece of their text bold. Original: iLf."
  [blocks]
  (mapv (fn [block] (update block :leaves (fn [leaves] (mapv #(update % :marks (fn [marks] (into [:b] marks))) leaves)))) blocks))

(defn cell-of
  "The cell of `spec` ({:rich text area, :text a string, :bold? :fill a Lucid color :tint? :align}): its text
  and its fill's nearest color (the tint's, outlined, when `:tint?`). Original: lLf."
  [theme {:keys [rich text bold? fill tint? align]}]
  (let [blocks (or (:blocks (when rich (text/read-area rich false)))
                   (when (and (string? text) (not (str/blank? text)))
                     [{:tag :p :indent 0 :leaves [{:text text :marks []}]}]))
        blocks (if bold? (some-> blocks bolded) blocks)
        css (some-> fill visible-color :css)
        color (when css (:key (palette/match theme css (if tint? [:tint] [:own :tint]))))]
    (cond-> {}
      (seq blocks) (assoc :blocks (build/cell-content blocks))
      align (assoc :text-align align)
      color (assoc :color color :deco (if tint? :outline :fill)))))

(defn- sized
  "`object` with the text size nearest to `px` Lucid pixels, else `default`."
  [object px default]
  (let [size (or (some->> px (* geometry/*scale*) (build/font-size-key object)) default)]
    (cond-> object size (text-state/set-font-size size))))

(defn grid
  "{:object :items} of the table in `rect` with columns in the proportions `fractions` and a row of cells
  for each of `rows` (each cell a spec for `cell-of`), its text the size of `px` (Lucid pixels).
  Original: nLf."
  [db file-id theme rect fractions rows px]
  (let [widths (table/widths (:width rect) fractions)
        rect (assoc rect :width (+ (reduce + widths) (* 2 (inc (count widths)))))
        {:keys [object items]} (table/make db file-id rect widths config rows
                                           (fn [row _ _ ci _] (cell-of theme (nth row ci nil))))]
    {:object (sized object px :s) :items items}))

;; ---------------------------------------------------------------------------
;; Table blocks

(defn- cell-key [prefix r c] (keyword (str prefix r "," c)))

(defn- merged
  "The [row column] of the cells a merged cell covers (all but the one it starts at). Original: URf."
  [props rows cols]
  (set (for [r (range rows) c (range cols)
             :let [{:keys [w h]} (get props (cell-key "CellSize_" r c))]
             :when (and (common/finite? w) (common/finite? h) (or (> w 1) (> h 1)))
             dr (range (min h (- rows r)))
             dc (range (min w (- cols c)))
             :when (not= [0 0] [dr dc])]
         [(+ r dr) (+ c dc)])))

(defn- fill-of
  "{:key :deco} of the fill of the cell of `row` and `col`: its own, else its row's or column's band,
  else the table's `base`, as the theme's own color or the tint's (outlined) if that is nearer; none
  for white. Original: eSf."
  [theme props base row col]
  (let [band (cond (true? (:BandedRows props)) row (true? (:BandedCols props)) col)
        chosen (or (visible-color (get props (cell-key "CellFill_" row col)))
                   (when band (visible-color (get props (if (even? band) :BandedColor1 :BandedColor2))))
                   (visible-color base))
        css (:css chosen)]
    (when css
      (let [own (palette/match theme css [:own])
            tint (palette/match theme css [:tint])
            pick (if (and tint own (< (:distance tint) (:distance own)))
                   (assoc tint :deco :outline)
                   (assoc own :deco :fill))]
        (when-not (= :white (:key pick)) pick)))))

(defn- default-align [props]
  (case (:TextAlign props) "left" :left "right" :right :center))

(defn table-object
  "{:object :items :angle} of the table block `n` whose fill by default is `base`, nil when its rows and
  columns can't make a table. Original: hSf."
  [db file-id theme base n]
  (let [{:keys [props rect]} n
        {:keys [RowHeights ColWidths]} props
        rows (if (sequential? RowHeights) (count RowHeights) 0)
        cols (if (sequential? ColWidths) (count ColWidths) 0)]
    (when (and (sequential? RowHeights) (sequential? ColWidths) (pos? rows) (pos? cols) (<= (* rows cols) 2000)
               (every? #(and (common/finite? %) (< 0 % 1e6)) (concat RowHeights ColWidths)))
      (let [cell-text (fn [r c] (get props (cell-key "Cell_" r c)))]
        (when (> (reduce + (for [r (range rows) c (range cols)] (let [t (:t (cell-text r c))] (if (string? t) (count t) 0)))) 100000)
          (read/reject! :too-large))
        (let [covered (merged props rows cols)
              widths (table/widths (:width rect) (mapv #(* % geometry/*scale*) ColWidths))
              rect (assoc rect :width (+ (reduce + widths) (* 2 (inc (count widths)))))
              {:keys [object items]} (table/make db file-id rect widths config (vec (range rows))
                                                 (fn [r _ _ c _]
                                                   (let [{:keys [blocks align]} (when-not (covered [r c]) (text/read-area (cell-text r c) false))
                                                         fill (fill-of theme props base r c)]
                                                     (cond-> {:text-align (or align (default-align props))}
                                                       (seq blocks) (assoc :blocks (build/cell-content blocks))
                                                       fill (assoc :color (:key fill) :deco (:deco fill))))))
              px (some (fn [i] (:font-size (text/read-area (cell-text (quot i cols) (mod i cols)) false))) (range (* rows cols)))]
          {:object (cond-> object px (sized px nil)) :items items :angle 0})))))

;; ---------------------------------------------------------------------------
;; Notation tables

(def ^:private notation-columns
  {"ERDEntityBlock" ["Field"] "ERDEntityBlock2" ["Key" "Field"] "ERDEntityBlock3" ["Field" "Type"] "ERDEntityBlock4" ["Key" "Field" "Type"]})

(defn notation-table?
  "Whether `class` is a notation table's. Original: LLf."
  [class]
  (or (contains? notation-columns class) (= "UMLClassBlock" class)))

(defn- field-numbers
  "The numbers of the fields of an entity (500 at most): as its order says, else those it has, less the
  hidden rows. Original: OLf."
  [props]
  (let [order (:FieldOrder props)
        hidden (if (sequential? (:HiddenRows props)) (set (:HiddenRows props)) #{})]
    (->> (if (and (sequential? order) (seq order) (every? #(and (common/finite? %) (pos? %)) order)) order (read/numbered props "Field"))
         (remove hidden) distinct (take 500))))

(defn- notation-rows
  "{:widths :rows} of what notation table `n` says: the rows being the areas of its cells. Original: VLf."
  [{:keys [class props rect]}]
  (if-let [columns (get notation-columns class)]
    (let [n (count columns)
          given (keep #(let [v (get props %)] (when (and (common/finite? v) (pos? v)) v)) (take (dec n) [:Column1 :Column2]))
          width (/ (:width rect) geometry/*scale*)]
      {:widths (if (= (count given) (dec n))
                 (conj (vec given) (max 1 (- width (reduce + given))))
                 (vec (repeat n 1)))
       :rows (into [(mapv #(when (= "Field" %) (:Name props)) columns)]
                   (map (fn [i] (mapv #(get props (keyword (str % i))) columns)))
                   (field-numbers props))})
    {:widths [1]
     :rows (into [[(:Title props)]]
                 (when-not (= 1 (:Simple props))
                   (concat (when (not= 0 (:Attributes props)) [[(:Text1 props)]]) [[(:Text2 props)]])))}))

(defn- word-width
  "How wide the longest word of the text of `area` is at `px`, by an estimate of its letters. Original: WLf."
  [area px]
  (+ 4 (* px (reduce max 0 (map (fn [word] (reduce + (map #(if (re-find #"[A-Z0-9]" (str %)) 0.72 0.58) word)))
                                (str/split (or (text/plain area) "") #"\s+"))))))

(defn notation-object
  "{:object :items :angle} of notation table block `n`, the columns as wide as their longest word at least.
  Original: XLf."
  [db file-id theme n]
  (let [{:keys [rect]} n
        {:keys [widths rows]} (notation-rows n)
        first-cell (some identity (first rows))
        probe {:data {:object-type :fresh-table}}
        key (or (some->> first-cell (#(text/read-area % false)) :font-size (* geometry/*scale*) (build/font-size-key probe)) :m)
        size (text-state/next-text-size probe true key)
        px (render/text-font-sizes size)
        pad (* 2 (:px (get table-render/metrics size)))
        fitted (table/widths (:width rect) widths)
        wide (vec (map-indexed (fn [i w] (max w (+ pad (reduce max 0 (map #(word-width (nth % i nil) px) rows))))) fitted))
        rect (assoc rect :width (+ (reduce + wide) (* 2 (inc (count wide)))))
        {:keys [object items]} (table/make db file-id rect wide config rows
                                           (fn [row ri _ ci _] (cell-of theme {:rich (nth row ci nil) :bold? (zero? ri)})))]
    {:object (text-state/set-font-size object size) :items items :angle 0}))

;; ---------------------------------------------------------------------------
;; Legends and timelines

(defn- readable?
  "Whether `area` has a text. Original: oLf."
  [area]
  (and (map? area) (string? (:t area)) (not (str/blank? (:t area)))))

(defn- first-px [area] (:font-size (text/read-area area false)))

(defn legend-object
  "{:object :items :angle} of legend block `n`: a row for each item (its text, on its color's tint) under
  the header, nil when it has neither. Original: JLf."
  [db file-id theme n]
  (let [{:keys [props rect]} n
        order (if (sequential? (:ItemOrder props)) (filter common/finite? (:ItemOrder props)) (read/numbered props "LegendItem_"))
        items (->> order
                   (keep (fn [i]
                           (let [item (get props (keyword (str "LegendItem_" i)))
                                 item (when (map? item) item)
                                 text (get props (keyword (str "LegendText_" i)))
                                 text (cond (readable? text) text
                                            (string? (:DefaultText item)) {:t (:DefaultText item) :m []})]
                             (when (or item (readable? text))
                               {:rich text :fill (when (= "color" (:Type item)) (:Value item)) :tint? true}))))
                   (take 200))
        header (when (readable? (:t_header props)) (:t_header props))]
    (when (or header (seq items))
      (let [{:keys [object items]}
            (grid db file-id theme rect [1]
                  (into (if header [[{:rich header :bold? true :align :center}]] []) (map vector) items)
                  (some first-px (map :rich items)))]
        {:object object :items items :angle 0}))))

(defn- thinned
  "`items` thinned to `n` at most, evenly through them. Original: yLf."
  [items n]
  (let [items (vec items) c (count items)]
    (if (<= c n)
      items
      (mapv #(nth items (js/Math.round (/ (* % (dec c)) (dec n)))) (range n)))))

(defn timeline-object
  "{:object :items :angle} of timeline block `n`: a row of its dates, nil when it has none. `fill` is the block's
  fill. Original: ELf."
  [db file-id theme n fill]
  (let [{:keys [props rect]} n
        ticks (map #(get props (keyword (str "tickMark_" %))) (take 100 (read/numbered props "tickMark_")))
        dates (thinned (filter readable?
                              (concat (when-not (false? (:DisplayStartFinishDates props)) [(:startDateText props)])
                                      (when-not (false? (:DisplayInterimDates props)) ticks)
                                      (when-not (false? (:DisplayStartFinishDates props)) [(:finishDateText props)])))
                      (max 2 (js/Math.floor (/ (:width rect) 47))))
        y (+ (:y rect) (max 0 (/ (- (:height rect) 38) 2)))]
    (when (seq dates)
      (let [shade (when (= "blockTimeline" (:TimelineType props)) fill)
            {:keys [object items]} (grid db file-id theme (assoc rect :y y :height (min (:height rect) 38))
                                         (vec (repeat (count dates) 1))
                                         [(mapv (fn [d] {:rich d :fill shade :align :center}) dates)]
                                         (first-px (first dates)))]
        {:object object :items items :angle 0}))))

;; ---------------------------------------------------------------------------
;; The dates of a timeline

(def ^:private month-names ["Jan" "Feb" "Mar" "Apr" "May" "Jun" "Jul" "Aug" "Sep" "Oct" "Nov" "Dec"])
(def ^:private day-names ["Sun" "Mon" "Tue" "Wed" "Thu" "Fri" "Sat"])

(defn- date-of
  "The date the text `s` says, nil when it says none. Original: qLf."
  [s]
  (when (string? s)
    (let [d (js/Date. s)] (when (common/finite? (.getTime d)) d))))

(defn- stepped
  "The date `n` steps of `unit` from `d`. Original: rLf."
  [d unit n]
  (let [y (.getUTCFullYear d) m (.getUTCMonth d) day (.getUTCDate d)
        t (case unit
            "days" (js/Date.UTC y m (+ day n))
            "weeks" (js/Date.UTC y m (+ day (* 7 n)))
            "months" (js/Date.UTC y (+ m n) (if (zero? n) day 1))
            "quarters" (if (zero? n) (js/Date.UTC y m day) (js/Date.UTC y (* 3 (+ (quot m 3) n)) 1))
            "years" (js/Date.UTC (+ y n) (if (zero? n) m 0) (if (zero? n) day 1))
            nil)]
    (when t (js/Date. t))))

(defn- date-label
  "What a date of `unit` is called in the head of a timeline. Original: uLf."
  [d unit]
  (let [month (nth month-names (.getUTCMonth d)) year (.getUTCFullYear d)]
    (case unit
      "days" (str (nth day-names (.getUTCDay d)) " " (.getUTCDate d))
      "weeks" (str month " " (.getUTCDate d))
      "months" (str month " " year)
      "quarters" (str "Q" (inc (quot (.getUTCMonth d) 3)) " " year)
      "years" (str year))))

(defn- dates
  "The dates of timeline `props` ({:label :month :weekend?}), nil when it has none or too many. Original: wLf."
  [{:keys [TimelineStart TimelineEnd TimelineUnits]}]
  (let [from (date-of TimelineStart) to (date-of TimelineEnd)]
    (when (and from to (<= (.getTime from) (.getTime to)) (contains? #{"months" "quarters" "years" "days" "weeks"} TimelineUnits))
      (let [all (vec (take 367 (take-while #(and % (<= (.getTime %) (.getTime to))) (map #(stepped from TimelineUnits %) (range)))))]
        (when (<= 1 (count all) 366)
          (vec (map-indexed (fn [i d]
                              {:label (date-label d TimelineUnits)
                               :month (when (and (= "days" TimelineUnits) (or (zero? i) (= 1 (.getUTCDate d))))
                                        (str (nth month-names (.getUTCMonth d)) " " (.getUTCFullYear d)))
                               :weekend? (and (= "days" TimelineUnits) (contains? #{0 6} (.getUTCDay d)))})
                            all)))))))

(defn dates-object
  "{:object :items :angle} of the dates node `n` of a timeline: a table with a column for each date (and a row
  of their months when they are days), nil when it has no dates. Original: xLf."
  [db file-id theme {:keys [props rect]}]
  (when-let [ds (dates props)]
    (let [shade (fn [d] (when (and (:weekend? d) (not (false? (:TimelineHighlightWeekends props)))) "#f2f3f5"))
          days? (= "days" (:TimelineUnits props))
          row (mapv (fn [d] {:text (:label d) :fill (shade d) :align :center :bold? (not days?)}) ds)
          rows (if days? [(mapv (fn [d] {:text (:month d) :fill (shade d) :bold? true}) ds) row] [row])
          {:keys [object items]} (grid db file-id theme rect (vec (repeat (count ds) 1)) rows nil)]
      {:object object :items items :angle 0})))

;; ---------------------------------------------------------------------------
;; Matrices

(defn matrix-object
  "{:object :items :angle} of the matrix node `n`: a table with a column for each of its columns, a row for each of
  its rows, and their names in bold, nil when it has none. Original: FLf."
  [db file-id theme {:keys [rows columns rect]}]
  (when (or (seq rows) (seq columns))
    (let [bold (fn [label] {:text label :bold? true})
          {:keys [object items]} (grid db file-id theme rect (vec (repeat (inc (count columns)) 1))
                                       (into [(into [{}] (map bold) columns)]
                                             (map (fn [label] (into [(bold label)] (repeat (count columns) {}))))
                                             rows)
                                       nil)]
      {:object object :items items :angle 0})))
