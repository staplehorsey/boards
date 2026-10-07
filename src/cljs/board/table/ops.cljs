(ns board.table.ops
  "What can be done to a table's rows and columns: inserting, removing,
  sorting and making the columns equally wide, and adding one with the plus
  strips (which selects its first cell). Original: the table's row and column
  operations (TZ, UZ and the table menu's items; main.js:335180-336170)."
  (:require [app.transit :as transit]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.table.model :as model]
            [board.table.render :as table-render]
            [board.table.select :as select]
            [board.table.state :as table-state]
            [common.table.state.ops]
            [common.table.state.undo]
            [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [items.state :as items]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(defn rendered
  "Table `id` drawn again from its items."
  [db id]
  (upd/update-object-f db id (fn [o] (render/render-object o (placeholder/render-context db (:parent-id o))))))

(defn- idx-between [db ids index]
  (let [idx-of (fn [id] (get-in (items/get-item db id) [:data :idx]))]
    (str-index/key-between (when (pos? index) (idx-of (nth ids (dec index))))
                           (when (< index (count ids)) (idx-of (nth ids index))))))

(defn- between
  "A number that sorts at place `index` among the `k` values of `by-id` (in
  the order of `ids`)."
  [by-id ids k index]
  (let [at (fn [i] (get-in by-id [(nth ids i) k]))
        n (count ids)]
    (cond (zero? n) 0
          (zero? index) (dec (at 0))
          (>= index n) (inc (at (dec n)))
          :else (/ (+ (at (dec index)) (at index)) 2))))

(defn insert-row
  "A row at place `index` (0 puts it first) of table `id`."
  [db id index]
  (let [table (items/get-item db id)
        {:keys [head-id rows]} (:data table)
        row-ids (model/ordered-ids rows :y)
        row-id (random-uuid)
        {:keys [py line]} (table-render/cell-metrics table)
        row {:item-id row-id :parent-id (:parent-id table) :item-type :tb-row :access :readwrite :owned? true
             :created (transit/now)
             :data {:head-id head-id :idx (idx-between db row-ids index) :order [1] :v 91}}
        table (assoc-in table [:data :rows row-id]
                        {:y (between rows row-ids :y index) :height (+ (* 2 py) line)})]
    (-> (upd/update-object db row)
        (upd/update-object table)
        (rendered id)
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/add-table-row))))

(defn insert-column
  "A column at place `index` of table `id`."
  [db id index]
  (let [table (items/get-item db id)
        {:keys [head-id cols rect]} (:data table)
        col-ids (model/ordered-ids cols :x)
        col-id (random-uuid)
        head (items/get-item db head-id)
        head-idx (let [idxs (map #(get-in head [:data :cols % :idx]) col-ids)]
                   (str-index/key-between (when (pos? index) (nth idxs (dec index)))
                                          (when (< index (count col-ids)) (nth idxs index))))
        ;; As wide as its neighbour.
        width (or (get-in cols [(nth col-ids (max 0 (dec index)) nil) :width]) model/column-width)
        table (-> table
                  (assoc-in [:data :cols col-id] {:x (between cols col-ids :x index) :width width})
                  (assoc-in [:data :rect :width] (+ (:width rect) width model/gap)))]
    (-> (cond-> db
          head (upd/update-object (assoc-in head [:data :cols col-id] {:idx head-idx :width width})))
        (upd/update-object table)
        (rendered id)
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/add-table-column))))

(defn header-shown? [db table]
  (not= :hide (get-in (items/get-item db (get-in table [:data :head-id])) [:data :head-style :deco])))

(defn remove-rows
  "The rows `row-ids` of table `id` are removed; the header row and the last
  row stay."
  [db id row-ids]
  (let [table (items/get-item db id)
        all (model/ordered-ids (get-in table [:data :rows]) :y)
        keep-first (when (header-shown? db table) (first all))
        removable (remove #(= % keep-first) row-ids)
        removable (take (dec (count all)) removable)]
    (if (empty? removable)
      db
      (let [heights (map #(get-in table [:data :rows % :height]) removable)
            table (-> (reduce #(update-in %1 [:data :rows] dissoc %2) table removable)
                      (update-in [:data :rect :height] - (+ (reduce + heights) (* model/gap (count removable)))))]
        (-> (reduce (fn [db row-id] (upd/update-object db (assoc (items/get-item db row-id) :deleted (transit/now))))
                    db removable)
            (upd/update-object table)
            (rendered id)
            (flow/call-event :common.table.state.undo/reg-checkpoint :undo/delete-table-rows))))))

(defn remove-columns
  "The columns `col-ids` of table `id` are removed; the last column stays."
  [db id col-ids]
  (let [table (items/get-item db id)
        {:keys [head-id cols]} (:data table)
        removable (take (dec (count cols)) col-ids)]
    (if (empty? removable)
      db
      (let [widths (map #(get-in cols [% :width]) removable)
            table (-> (reduce #(update-in %1 [:data :cols] dissoc %2) table removable)
                      (update-in [:data :rect :width] - (+ (reduce + widths) (* model/gap (count removable)))))
            head (items/get-item db head-id)
            rows (filter #(and (= :tb-row (:item-type %)) (= head-id (get-in % [:data :head-id])) (not (:deleted %)))
                         (vals (items/children db (:parent-id table))))]
        (-> (reduce (fn [db row] (upd/update-object db (update-in row [:data :cells] #(apply dissoc % removable))))
                    (cond-> db
                      head (upd/update-object (update-in head [:data :cols] #(apply dissoc % removable))))
                    (filter #(some (get-in % [:data :cells]) removable) rows))
            (upd/update-object table)
            (rendered id)
            (flow/call-event :common.table.state.undo/reg-checkpoint :undo/delete-table-columns))))))

(defn- sort-key [text]
  (let [n (js/parseFloat text)]
    (if (js/isNaN n) [1 (str/lower-case text)] [0 n])))

(defn sort-rows
  "The body rows of table `id` ordered by the text of column `col-id`."
  [db id col-id descending?]
  (let [table (items/get-item db id)
        all (model/ordered-ids (get-in table [:data :rows]) :y)
        body (if (header-shown? db table) (rest all) all)
        text-of (fn [row-id]
                  (apply str (map (comp nodes/text :content val)
                                  (sort-by (comp str :idx val) (table-render/row-cells (items/get-item db row-id) col-id)))))
        sorted (cond-> (vec (sort-by (comp sort-key text-of) body)) descending? rseq)
        ys (map #(get-in table [:data :rows % :y]) body)
        idxs (map #(get-in (items/get-item db %) [:data :idx]) body)
        table (reduce (fn [t [row-id y]] (assoc-in t [:data :rows row-id :y] y)) table (map vector sorted ys))]
    (-> (reduce (fn [db [row-id idx]] (upd/update-object db (assoc-in (items/get-item db row-id) [:data :idx] idx)))
                db (map vector sorted idxs))
        (upd/update-object table)
        (rendered id)
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/sort-table))))

(defn equalize-columns
  "The columns of table `id` all as wide as each other."
  [db id]
  (let [table (items/get-item db id)
        {:keys [cols rect]} (:data table)
        col-ids (model/ordered-ids cols :x)
        widths (model/column-widths (count col-ids) (:width rect))
        table (reduce (fn [t [col-id w]] (assoc-in t [:data :cols col-id :width] w)) table (map vector col-ids widths))]
    (-> (upd/update-object db table)
        (rendered id)
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/resize-table-columns))))

;; The events of the table's menu and bar. Each ends with the selection on
;; the cells it leaves where they were.
(flow/reg-event :common.table.state.ops/insert-row
                (fn [db id index] (-> (insert-row db id index) (select/select id [index 0] [index 0] :cells))))
(flow/reg-event :common.table.state.ops/insert-column
                (fn [db id index] (-> (insert-column db id index) (select/select id [0 index] [0 index] :cells))))
(flow/reg-event :common.table.state.ops/delete-selected-rows
                (fn [db id row-ids] (-> (remove-rows db id row-ids) (select/clear id))))
(flow/reg-event :common.table.state.ops/delete-selected-columns
                (fn [db id col-ids] (-> (remove-columns db id col-ids) (select/clear id))))
(flow/reg-event :common.table.state.ops/sort-rows-by-column sort-rows)
(flow/reg-event ::equalize-columns equalize-columns)

(flow/reg-event ::add-column
                ;; The plus strip at the right: a column at the end, its first cell selected.
                (fn [db vk id]
                  (let [n (count (get-in (items/get-item db id) [:data :cols]))]
                    (-> (table-state/add-column db vk id) (select/select id [0 n] [0 n] :cells)))))

(flow/reg-event ::add-row
                ;; The plus strip at the bottom: a row at the end, its first cell selected.
                (fn [db vk id]
                  (let [n (count (get-in (items/get-item db id) [:data :rows]))]
                    (-> (table-state/add-row db vk id) (select/select id [n 0] [n 0] :cells)))))

;; ---------------------------------------------------------------------------
;; Moving columns and rows by their grips, and resizing columns by the lines
;; between them. Original: common.table.reorder.* and common.table.resize.*
;; (reorder-columns b5j, dnd-root c_j, resize E_j; main.js:467213, 467850,
;; 500671).

(defn- moved-order
  "The ids `all` with the block `moved` (adjacent ones, in order) put back
  at place `target` among the others; nil when that leaves the order as it is."
  [all moved target]
  (let [gone (set moved)
        others (vec (remove gone all))
        order (vec (concat (take target others) moved (drop target others)))]
    (when (not= order (vec all)) order)))

(defn- reindexed
  "Gives the items of `ids` (in the new order, `old` the order they had) idx
  keys that sort in that order, changing only those of the moved block.
  `idx-of` and `set-idx` read and write an id's key."
  [db order moved idx-of set-idx]
  (let [moved? (set moved)
        n (count order)
        start (first (keep-indexed (fn [i id] (when (moved? id) i)) order))
        before (when (pos? start) (idx-of db (nth order (dec start))))
        after (let [j (+ start (count moved))] (when (< j n) (idx-of db (nth order j))))]
    (second (reduce (fn [[prev db] id]
                      (let [k (str-index/key-between prev after)]
                        [k (set-idx db id k)]))
                    [before db] moved))))

(defn move-columns*
  "The columns `col-ids` (adjacent, in order) of table `id` put at place `target`
  among the other columns. Their cells are selected after. Not yet undoable."
  [db id col-ids target]
  (let [table (items/get-item db id)
        {:keys [head-id cols]} (:data table)
        all (model/ordered-ids cols :x)]
    (if-let [order (moved-order all col-ids target)]
      (let [head (items/get-item db head-id)
            db (reindexed db order col-ids
                          (fn [db c] (get-in (items/get-item db head-id) [:data :cols c :idx]))
                          (fn [db c k] (upd/update-object db (assoc-in (items/get-item db head-id) [:data :cols c :idx] k))))
            table (reduce (fn [t [i c]] (assoc-in t [:data :cols c :x] i)) table (map-indexed vector order))
            at (model/index-of order (first col-ids))
            nr (count (get-in table [:data :rows]))]
        (-> (upd/update-object db table)
            (rendered id)
            (select/select id [0 at] [(dec nr) (+ at (dec (count col-ids)))] :cols)))
      db)))

(defn move-columns
  "`move-columns*`, undoable."
  [db id col-ids target]
  (-> (move-columns* db id col-ids target) (flow/call-event :common.table.state.undo/reg-checkpoint :undo/reorder-table-columns)))

(defn move-rows*
  "The rows `row-ids` (adjacent, in order) of table `id` put at place `target`
  among the other rows. Their cells are selected after. Not yet undoable."
  [db id row-ids target]
  (let [table (items/get-item db id)
        all (model/ordered-ids (get-in table [:data :rows]) :y)]
    (if-let [order (moved-order all row-ids target)]
      (let [db (reindexed db order row-ids
                          (fn [db r] (get-in (items/get-item db r) [:data :idx]))
                          (fn [db r k] (upd/update-object db (assoc-in (items/get-item db r) [:data :idx] k))))
            table (reduce (fn [t [i r]] (assoc-in t [:data :rows r :y] i)) table (map-indexed vector order))
            at (model/index-of order (first row-ids))
            nc (count (get-in table [:data :cols]))]
        (-> (upd/update-object db table)
            (rendered id)
            (select/select id [at 0] [(+ at (dec (count row-ids))) (dec nc)] :rows)))
      db)))

(defn move-rows
  "`move-rows*`, undoable."
  [db id row-ids target]
  (-> (move-rows* db id row-ids target) (flow/call-event :common.table.state.undo/reg-checkpoint :undo/reorder-table-rows)))

(flow/reg-event ::move-columns move-columns)
(flow/reg-event ::move-rows move-rows)

(def min-column-width 30)

(defn resized
  "Table `table` with column `col-id` `width` wide: the table grows with it,
  or with `lock?` keeps its size (the last column gives way, as it renders)."
  [table col-id width lock?]
  (let [old (get-in table [:data :cols col-id :width])
        width (max min-column-width width)]
    (cond-> (assoc-in table [:data :cols col-id :width] width)
      (not lock?) (update-in [:data :rect :width] + (- width old)))))
