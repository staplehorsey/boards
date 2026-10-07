(ns board.table.clipboard
  "Copying, cutting and pasting the selected cells of a table: the cells'
  text goes on the clipboard as tab separated lines, and with it the table's
  columns and the cells' blocks as the original's :table-hiccup, in the
  clipboard html's data-whi-clipboard span. Pasting puts text (or such cells)
  into the cells from the selected one on. Original: the table's copy and paste
  (the :table-hiccup of the clipboard's whi payload; common.table.*)."
  (:require [board.object.state.upd :as upd]
            [board.selection.state]
            [board.table.model :as model]
            [board.table.ops :as ops]
            [board.table.render :as table-render]
            [board.table.select :as select]
            [board.undo.state :as undo]
            [clojure.string :as str]
            [cljs.reader :as reader]
            [common.clipboard.state]
            [common.table.state.ops]
            [common.table.state.table :as table-state]
            [common.table.state.undo]
            [editor.core.model.nodes :as nodes]
            [goog.string :as gstring]
            [items.state :as items]
            [red.hooks :as hooks]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(def ^:private attr "data-whi-clipboard")

(defn cells-of
  "The table `id` and its selected cells {:table :sel :rows :cols}, nil when it
  has none selected."
  [db id]
  (let [table (table-state/table db id)
        sel (get-in db [model/selection-key id])]
    (when (and sel (= :fresh-table (get-in table [:data :object-type])))
      (assoc (model/selected-ids table sel) :table table :sel sel))))

(defn selected-cells
  "The table and its selected cells {:table :sel :rows :cols} when exactly
  one table is selected on the board of `vk` and has cells selected, else nil."
  [db vk]
  (let [ids (flow/sub db :board.selection.state/selected-object-ids vk)]
    (when (= 1 (count ids))
      (cells-of db (first ids)))))

(defn- cell-text [db row-id col-id]
  (->> (table-render/row-cells (items/get-item db row-id) col-id)
       (sort-by (comp str :idx val))
       (map (comp nodes/text :content val))
       (str/join "\n")))

(defn payload-of
  "What copying the selected cells of table `id` puts on the clipboard: {:text
  :html}, nil without selected cells."
  [db id]
  (when-let [{:keys [table rows cols]} (cells-of db id)]
    (let [head (items/get-item db (get-in table [:data :head-id]))
          texts (mapv (fn [r] (mapv #(cell-text db r %) cols)) rows)
          hiccup {:table-hiccup {:head-style (:head-style (:data head))
                                 :table-style (get-in table [:data :table-style])
                                 :cols (mapv (fn [c] {:width (get-in table [:data :cols c :width])
                                                      :idx (get-in head [:data :cols c :idx])}) cols)
                                 :rows (mapv (fn [row] (mapv (fn [t] [{} [:p t]]) row)) texts)}}]
      {:text (str/join "\n" (map #(str/join "\t" %) texts))
       :html (str "<span " attr "=\"" (gstring/htmlEscape (pr-str hiccup)) "\n\"></span>"
                  "<table cellspacing=\"0\" cellpadding=\"0\"><tbody>"
                  (apply str (for [row texts]
                               (str "<tr>" (apply str (for [t row] (str "<td>" (gstring/htmlEscape t) "</td>"))) "</tr>")))
                  "</tbody></table>")})))

(defn- parse-html
  "The cells' lines in clipboard `html`'s :table-hiccup, if it has one."
  [html]
  (when-let [[_ data] (and html (re-find (re-pattern (str attr "=\"([^\"]*)\"")) html))]
    (try (when-let [rows (get-in (reader/read-string (gstring/unescapeEntities data)) [:table-hiccup :rows])]
           (mapv (fn [row] (mapv (fn [[_ [_ t]]] (str t)) row)) rows))
         (catch :default _ nil))))

(defn- parse-text [text]
  (mapv #(str/split % #"\t" -1) (str/split text #"\r?\n" -1)))

(defn- cell-value [text]
  {:blocks (if (str/blank? text)
             nil
             {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content (nodes/build [{:text text :marks []}])}})
   :marks #{}})

(defn- set-cell [db row-id col-id text]
  (let [row (items/get-item db row-id)
        value (cell-value text)]
    (if (:blocks value)
      (upd/update-object db (assoc-in row [:data :cells col-id] value))
      (upd/update-object db (update-in row [:data :cells] dissoc col-id)))))

(defn payload
  "What copying the selected cells of the board `vk` puts on the clipboard."
  [db vk]
  (when-let [{:keys [table]} (selected-cells db vk)]
    (payload-of db (:item-id table))))

(defn clear-of
  "Empties the selected cells of table `id` (cut)."
  [db id]
  (if-let [{:keys [table rows cols]} (cells-of db id)]
    (-> (reduce (fn [db [r c]] (set-cell db r c "")) db (for [r rows c cols] [r c]))
        (ops/rendered (:item-id table))
        (flow/call-event :common.table.state.undo/reg-checkpoint :undo/clear-table-cells))
    db))

(defn clear
  "Empties the selected cells of the board `vk` (cut)."
  [db vk]
  (if-let [{:keys [table]} (selected-cells db vk)]
    (clear-of db (:item-id table))
    db))

(defn paste-into
  "Puts the clipboard's lines into table `id`'s cells from the selected one on
  (those past the table are left out); nil when no cells are selected or it
  holds nothing to put there."
  [db id {:keys [html text]}]
  (when-let [{:keys [table sel]} (cells-of db id)]
    (when-let [lines (or (parse-html html) (when (string? text) (parse-text text)))]
      (let [[row-ids col-ids] (select/dims table)
            {:keys [r0 c0]} (select/bounds sel)
            cells (for [[ri line] (map-indexed vector lines)
                        [ci t] (map-indexed vector line)
                        :let [r (get row-ids (+ r0 ri)) c (get col-ids (+ c0 ci))]
                        :when (and r c)]
                    [r c t])]
        (when (seq cells)
          (-> (reduce (fn [db [r c t]] (set-cell db r c t)) db cells)
              (ops/rendered (:item-id table))
              ;; The cells it filled are selected.
              (select/select (:item-id table) [r0 c0]
                             [(min (dec (count row-ids)) (+ r0 (dec (count lines))))
                              (min (dec (count col-ids)) (+ c0 (dec (apply max (map count lines)))))] :cells)
              (undo/reg-checkpoint :operation :undo/paste)))))))

(defn paste
  "`paste-into` the table of the board `vk` that has cells selected."
  [db vk data]
  (when-let [{:keys [table]} (selected-cells db vk)]
    (paste-into db (:item-id table) data)))

(flow/reg-event :common.table.state.ops/clear-selected-cells clear)

;; Pasting into selected cells (the board's own paste leaves them alone).
(hooks/add-hook :common.clipboard.state/paste ::paste-cells
                (fn [db vk data] (or (when (map? vk) (paste db vk data)) db)))
