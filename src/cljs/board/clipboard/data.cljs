(ns board.clipboard.data
  "Reading what the clipboard holds for a board: a link, a table (the rows
  of a spreadsheet, or an HTML table), the list items of plain text, and
  the text, tables and pictures of HTML. Original: the clipboard model
  (A4b, Q4b, z2b, A3b, o2b/l1b/Y0b; main.js:200832-201530, 224081)."
  (:require [clojure.string :as str]
            [editor.core.model.html :as html]
            [editor.core.model.nodes :as nodes]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [uni.core.str-index :as str-index]))

;; ---------------------------------------------------------------------------
;; Links

(defn url?
  "Whether `text` is a web address and nothing else. Original: VZa."
  [text]
  (and (string? text)
       (try (contains? #{"http:" "https:"} (.-protocol (js/URL. text)))
            (catch :default _ false))))

;; ---------------------------------------------------------------------------
;; Text

(def ^:private weak-markdown
  "Original: VVb (the weak signs; the strong ones are UVb)."
  [#"\*\*.+?\*\*" #"__.+?__" #"(?:^|[^*])\*[^*\s].+?\*(?!\*)" #"(?:^|[^_])_[^_\s].+?_(?!_)"
   #"(?m)^[*-] \S" #"(?m)^> " #"(?m)^\d+\. "])

(defn markdown?
  "Whether pasted text reads as markdown: any strong sign, or any weak one
  (the editor wants two). Original: WVb."
  [text]
  (boolean (and (string? text)
                (or (mrkdwn/markdown-text? text)
                    (and (re-find #"(?m)[#*_`>|~\[]|^- |^ {0,3}-{3}|^\d+\. " text)
                         (some #(re-find % text) weak-markdown))))))

(defn- plain-line
  "A line of plain text as a block: leading indentation (two spaces or a tab a
  level), a list marker (`- `, `* ` or `1. `) and the text. Original: Q4b."
  [line]
  (when-not (str/blank? line)
    (let [[whole indent marker] (re-find #"^((?:\s{2}|\t)*)\s*([*-] |\d+\. )?" line)
          level (quot (reduce + (map #(if (= "\t" (str %)) 2 1) indent)) 2)
          rest-text (subs line (count whole))
          marker (when (and marker (not (str/blank? rest-text))) (str/trim marker))
          text (if (str/blank? rest-text) line rest-text)]
      (cond-> {:tag (cond (nil? marker) :p (re-find #"\d+\.?" marker) :ol :else :ul)
               :leaves [{:text (str/trim text) :marks []}]}
        (pos? level) (assoc :indent level)))))

(defn plain-blocks
  "The blocks of plain text, one per non-blank line. Original: Q4b."
  [text]
  (not-empty (vec (keep plain-line (str/split-lines (str text))))))

(defn markdown-blocks
  "The blocks of markdown text. Original: SVb."
  [text]
  (not-empty (vec (mrkdwn/parse-blocks (str/trim-newline (str text))))))

(defn text-blocks
  "The blocks pasted text makes: markdown when it reads as markdown, else a
  block per line. Original: the text branch of osd."
  [text]
  (when-not (str/blank? text)
    (if (markdown? text) (markdown-blocks text) (plain-blocks text))))

(defn lines-blocks
  "A paragraph per line of `text`, as it is. Original: smf."
  [text]
  (mapv (fn [line] {:tag :p :leaves (if (str/blank? line) [] [{:text line :marks []}])})
        (str/split-lines (str/trim (str text)))))

(defn blocks->content
  "The content of a text object made of `blocks` ([{:tag :indent :checked?
  :leaves}]). Original: LD."
  [blocks]
  (if (empty? blocks)
    {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content []}}
    (second (reduce (fn [[prev out] {:keys [tag indent checked? leaves]}]
                      (let [k (str-index/key-between prev nil)
                            tag (or tag :p)]
                        [k (assoc out (random-uuid)
                                  (cond-> {:tag tag :idx k :content (nodes/build leaves)}
                                    (pos? (or indent 0)) (assoc :indent indent)
                                    (= :checklist tag) (assoc :checked? (boolean checked?))))]))
                    [nil {}] blocks))))

;; ---------------------------------------------------------------------------
;; Tables

(defn- tsv-rows
  "The rows of tab separated `text`: cells may be quoted, with \"\" for a
  quote, and hold new lines. Original: y2b."
  [text]
  (let [n (count text)]
    (loop [i 0 cell nil row [] rows []]
      (cond
        (>= i n)
        (if (or cell (seq row))
          (conj rows (conj row (or cell "")))
          rows)

        (and (nil? cell) (= \" (nth text i)))
        (let [[s j] (loop [j (inc i) acc ""]
                      (cond (>= j n) [acc j]
                            (= \" (nth text j)) (if (and (< (inc j) n) (= \" (nth text (inc j))))
                                                  (recur (+ j 2) (str acc "\""))
                                                  [acc (inc j)])
                            :else (recur (inc j) (str acc (nth text j)))))]
          (recur j s row rows))

        (= \tab (nth text i)) (recur (inc i) nil (conj row (or cell "")) rows)

        (or (= \newline (nth text i)) (= \return (nth text i)))
        (recur (if (and (= \return (nth text i)) (< (inc i) n) (= \newline (nth text (inc i)))) (+ i 2) (inc i))
               nil [] (conj rows (conj row (or cell ""))))

        :else
        (recur (inc i) (str cell (nth text i)) row rows)))))

(defn- plain-cell [s] {:blocks (when-not (str/blank? s) [{:tag :p :leaves [{:text s :marks []}]}])})

(defn text-table
  "The table `text` copied from a spreadsheet holds, as {:rows [[cell]]}
  where a cell is {:blocks [block] :align}: several rows of the same number
  of cells (more than one), or one row of several. Original: z2b, with the
  rules of n3b and b3b."
  [text]
  (when (and (string? text) (str/includes? text "\t"))
    (let [rows (tsv-rows text)
          widths (distinct (map count rows))
          wide? (some #(> (count %) 1) rows)]
      (when (and wide?
                 (or (and (> (count rows) 1) (= 1 (count widths)))
                     (= 1 (count rows))))
        {:rows (mapv #(mapv plain-cell %) rows)}))))

(defn loose-table
  "The rows of `text` as a table, tab separated cells in a row, the rows padded
  to the widest. Original: z2b as the Table option takes it."
  [text]
  (let [rows (tsv-rows (str text))
        width (apply max 1 (map count rows))]
    {:rows (mapv (fn [row] (vec (take width (concat (map plain-cell row) (repeat {}))))) rows)}))

(defn- cell-span [^js cell attr]
  (let [n (js/parseInt (or (.getAttribute cell attr) "1") 10)]
    (if (and (pos? n) (<= n 1000)) n 1)))

(defn- cell-align [^js cell]
  (let [a (or (.getAttribute cell "align")
              (second (re-find #"text-align\s*:\s*(\w+)" (or (.getAttribute cell "style") ""))))]
    (case (some-> a str/trim str/lower-case) "center" :center "right" :right "left" :left nil)))

(defn- table-grid
  "The cells of an HTML table laid out with their column and row spans:
  {[row col] cell}, the spanned places holding an empty cell. Original: Y0b, j1b."
  [^js table]
  (let [rows (array-seq (.querySelectorAll table "tr"))
        own-rows (filter #(= table (.closest ^js % "table")) rows)]
    (loop [rs own-rows r 0 grid {}]
      (if-let [^js tr (first rs)]
        (let [cells (filter #(#{"TD" "TH"} (.-tagName ^js %)) (array-seq (.-children tr)))
              grid (loop [cs cells c 0 grid grid]
                     (if-let [^js cell (first cs)]
                       (let [c (loop [c c] (if (contains? grid [r c]) (recur (inc c)) c))
                             cs-n (cell-span cell "colspan")
                             rs-n (cell-span cell "rowspan")
                             content {:blocks (html/parse-blocks (.-innerHTML cell)) :align (cell-align cell)
                                      :header? (= "TH" (.-tagName cell))}
                             grid (reduce (fn [g [dr dc]] (assoc g [(+ r dr) (+ c dc)] (if (= [0 0] [dr dc]) content {})))
                                          grid (for [dr (range rs-n) dc (range cs-n)] [dr dc]))]
                         (recur (next cs) (+ c cs-n) grid))
                       grid))]
          (recur (next rs) (inc r) grid))
        grid))))

(defn- html-table
  "An HTML table as {:rows [[cell]] :header?}, or nil when it has more than
  1000 cells."
  [^js table]
  (let [grid (table-grid table)
        n-rows (inc (apply max -1 (map first (keys grid))))
        n-cols (inc (apply max -1 (map second (keys grid))))]
    (when (and (pos? n-rows) (pos? n-cols) (<= (* n-rows n-cols) 10000))
      {:rows (vec (for [r (range n-rows)] (vec (for [c (range n-cols)] (get grid [r c] {})))))
       :header? (boolean (some :header? (vals (select-keys grid (for [c (range n-cols)] [0 c])))))})))

;; ---------------------------------------------------------------------------
;; HTML

(defn- contains-breaking? [^js node]
  (and (= 1 (.-nodeType node)) (some? (.querySelector node "table, img"))))

(defn html-items
  "The pieces of pasted HTML in the order they come in, where tables and
  pictures are pieces of their own and the text around them is read as
  blocks: [{:type :blocks :blocks} {:type :table :table} {:type :image :src}].
  Original: WYb with the tags a board text, image and table keep (o4b)."
  [html-text]
  (let [doc (.parseFromString (js/DOMParser.) html-text "text/html")
        pending (atom [])
        out (atom [])
        flush! (fn []
                 (when (seq @pending)
                   (when-let [blocks (html/parse-blocks (apply str @pending))]
                     (swap! out conj {:type :blocks :blocks blocks}))
                   (reset! pending [])))
        walk (fn walk [^js node]
               (cond
                 (and (= 1 (.-nodeType node)) (= "TABLE" (.-tagName node)))
                 (do (flush!)
                     (when-let [t (html-table node)] (swap! out conj {:type :table :table t})))

                 (and (= 1 (.-nodeType node)) (= "IMG" (.-tagName node)))
                 (do (flush!)
                     (when-let [src (not-empty (.getAttribute node "src"))]
                       (swap! out conj {:type :image :src src})))

                 (contains-breaking? node)
                 (doseq [child (array-seq (.-childNodes node))] (walk child))

                 (= 3 (.-nodeType node)) (swap! pending conj (.-textContent node))
                 (= 1 (.-nodeType node)) (swap! pending conj (.-outerHTML node))))]
    (doseq [child (array-seq (.. doc -body -childNodes))] (walk child))
    (flush!)
    @out))

(defn html-has?
  "Whether `html-text` has a table (:table) or a picture (:image) in it."
  [html-text kind]
  (boolean (and (seq html-text)
                (re-find (case kind :table #"(?i)<table(?:[\s>/])" :image #"(?i)<img(?:[\s>/])") html-text))))
