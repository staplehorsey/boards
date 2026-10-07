(ns board.mermaid.parse
  "Reads Mermaid flowchart text (graph or flowchart, TD TB LR RL BT) into a graph:
  {:direction :nodes {id node} :order [id] :edges [edge] :subgraphs {id subgraph}
  :subgraph-order [id]} with
    node      {:id :text :shape-type :angle :classes [name] :style {attr value} :subgraph id}
    edge      {:from :to :text :from-end :to-end :line-style :style}
    subgraph  {:id :text :direction :parent id}
  Lines or statements that are not flowchart syntax are skipped, as the
  original's grammar does with its unparsable lines. Original:
  board.mermaid.state's parser (the instaparse grammar S4e with T4e, C4e,
  X5e and its builders Q4e, L5e, O5e, W5e, B5e; main.js:268037-268377,
  471934)."
  (:require [clojure.string :as str]))

(def ^:private directions {"TB" :td "TD" :td "BT" :bt "RL" :rl "LR" :lr})

(defn- strip-fence
  "The diagram inside a ```mermaid or ``` fence, and without a --- front matter.
  Original: C4e."
  [text]
  (let [fenced (or (second (re-find #"(?s)```mermaid\n(.*?)\n```" text))
                   (second (re-find #"(?s)```\n(.*?)\n```" text))
                   text)]
    (if (str/starts-with? fenced "---\n")
      (if-let [i (str/index-of fenced "\n---" 4)]
        (let [rest (subs fenced (+ i 4))] (if (str/starts-with? rest "\n") (subs rest 1) rest))
        fenced)
      fenced)))

;; ---------------------------------------------------------------------------
;; Nodes

(def ^:private shape-types
  "[open close] to [shape-type angle]. Original: Q4e."
  {["([" "])"] [:pill]
   ["[\\" "/]"] [:trapezoid 180]
   ["[" "]"] [:rect]
   ["[\\" "\\]"] [:flipped-parallelogram]
   ["((" "))"] [:ellipse]
   ["{{" "}}"] [:hexagon 90]
   [">" "]"] [:rect]
   ["[[" "]]"] [:rect]
   ["{" "}"] [:diamond]
   ["[/" "\\]"] [:trapezoid]
   ["[/" "/]"] [:parallelogram]
   ["[(" ")]"] [:cylinder]
   ["(" ")"] [:rect]
   ["(((" ")))"] [:ellipse]})

(def ^:private opens ["(((" "((" "([" "[[" "[(" "[/" "[\\" "{{" "[" "(" "{" ">"])
(def ^:private closes [")))" "))" "])" ")]" "]]" "}}" "/]" "\\]" "]" ")" "}"])

(defn- starts-with-at? [s i token] (and (<= (+ i (count token)) (count s)) (= token (subs s i (+ i (count token))))))

(defn- first-token [s i tokens] (some #(when (starts-with-at? s i %) %) tokens))

(defn- ows [s i] (loop [i i] (if (and (< i (count s)) (#{\space \tab} (nth s i))) (recur (inc i)) i)))

(defn- id-char? [c] (re-matches #"[a-zA-Z0-9/_]" c))

(defn- read-id
  "[id next] of the node id at `i`, plain or quoted."
  [s i]
  (if (starts-with-at? s i "\"")
    (let [j (loop [j (inc i)] (when (< j (count s)) (if (id-char? (nth s j)) (recur (inc j)) j)))]
      (when (and j (> j (inc i)) (starts-with-at? s j "\""))
        [(subs s (inc i) j) (inc j)]))
    (let [j (loop [j i] (if (and (< j (count s)) (id-char? (nth s j))) (recur (inc j)) j))]
      (when (> j i) [(subs s i j) j]))))

(defn- read-label
  "[text close next] of the label from `i` up to a closing delimiter."
  [s i]
  (loop [j i]
    (when (<= j (count s))
      (cond
        (= j (count s)) nil
        (starts-with-at? s j "\"")
        (when-let [e (str/index-of s "\"" (inc j))] (recur (inc e)))
        :else
        (if-let [close (first-token s j closes)]
          [(subs s i j) close (+ j (count close))]
          (let [c (nth s j)]
            (cond (#{\newline \[ \] \{ \} \( \) \|} c) nil
                  :else (recur (inc j)))))))))

(defn- clean-text
  "A label without its quotes, <br> as a line break. Original: H4e, z4e."
  [text]
  (let [text (str/trim text)
        text (cond (and (str/starts-with? text "\"`") (str/ends-with? text "`\"") (>= (count text) 4)) (subs text 2 (- (count text) 2))
                   (and (str/starts-with? text "\"") (str/ends-with? text "\"") (>= (count text) 2)) (subs text 1 (dec (count text)))
                   :else text)]
    (str/replace text #"<br\s*/?>" "\n")))

(defn- read-node
  "[node next] of the node at `i`: id, then maybe its shape and label, then maybe :::class."
  [s i]
  (when-let [[id j] (read-id s i)]
    (let [k (ows s j)
          open (first-token s k opens)
          attrs (when open
                  (when-let [[label close end] (read-label s (+ k (count open)))]
                    {:label label :open open :close close :end end}))
          [j shape] (if attrs
                      [(:end attrs) (get shape-types [(:open attrs) (:close attrs)])]
                      [j nil])
          class (when-let [[_ c] (re-find #"^:::([a-zA-Z0-9_]+(?:-[a-zA-Z0-9_]+)*)" (subs s j))]
                  c)
          j (if class (+ j 3 (count class)) j)]
      [(cond-> {:id id}
         attrs (assoc :text (clean-text (:label attrs)))
         (first shape) (assoc :shape-type (first shape))
         (second shape) (assoc :angle (second shape))
         class (assoc :classes [class]))
       j])))

(defn- read-group
  "[[node] next] of nodes joined by &."
  [s i]
  (when-let [[node j] (read-node s i)]
    (loop [nodes [node] j j]
      (let [k (ows s j)]
        (if (starts-with-at? s k "&")
          (if-let [[n j'] (read-node s (ows s (inc k)))]
            (recur (conj nodes n) j')
            nil)
          [nodes j])))))

;; ---------------------------------------------------------------------------
;; Links

(def ^:private link-shapes
  "The link shapes. Original: link-shape of the grammar."
  [#"^-+>" #"^---+" #"^-\.+-" #"^-?\.+->" #"^==+>" #"^===+" #"^~~+" #"^--+o" #"^--+x" #"^<--+>" #"^o--+o" #"^x--+x"])

(defn- link-shape-at
  "The longest link shape at `i`."
  [s i]
  (let [rest (subs s i)]
    (->> link-shapes (keep #(re-find % rest)) (sort-by count >) first)))

(defn- end-type [c] (case c "<" :arrow ">" :arrow "o" :circle "x" :diamond nil))

(defn- link-info
  "The ends and line of the link shape `shape`. Original: L5e."
  [shape]
  (if (nil? shape)
    {:to-end :arrow}
    (cond-> {:from-end (end-type (when (#{"<" "o" "x"} (subs shape 0 1)) (subs shape 0 1)))
             :to-end (let [l (subs shape (dec (count shape)))] (when (#{">" "o" "x"} l) (end-type l)))}
      (str/includes? shape ".-") (assoc :line-style :dashes)
      (str/includes? shape "==") (assoc :line-style :fill)
      (str/starts-with? shape "~~") (assoc :line-style :invisible))))

(defn- read-pipe-label
  "[text next] of |text| at `i` (the closing | optional), or [nil i]."
  [s i]
  (let [k (ows s i)]
    (if (starts-with-at? s k "|")
      (if-let [e (str/index-of s "|" (inc k))]
        [(clean-text (subs s (inc k) e)) (inc e)]
        [(clean-text (subs s (inc k))) (count s)])
      [nil i])))

(defn- read-link
  "[link next] of the link at `i`: its ends, line and text."
  [s i]
  (if-let [shape (link-shape-at s i)]
    (let [[text j] (read-pipe-label s (+ i (count shape)))]
      [(assoc (link-info shape) :text text) j])
    (when-let [prefix (first-token s i ["--" "==" "-." "~~"])]
      ;; -- text --> : the text runs to the closing link shape.
      (let [start (+ i (count prefix))
            stop (loop [j (inc start)]
                   (cond (> j (count s)) nil
                         (= j (count s)) nil
                         (#{\newline \[ \] \{ \} \( \)} (nth s j)) nil
                         (or (link-shape-at s j) (starts-with-at? s j "--")) j
                         :else (recur (inc j))))]
        (when stop
          (let [text (str/trim (let [t (subs s start stop)] (if (str/starts-with? t "|") (str/replace t #"\|" "") t)))
                shape (or (link-shape-at s stop) "--")
                info (link-info (if (= shape "--") (str prefix "-") shape))]
            (when (seq text)
              [(assoc info :text (clean-text text)) (+ stop (count shape))])))))))

;; ---------------------------------------------------------------------------
;; Styles

(def ^:private style-attributes
  ["stroke-dasharray" "strokedasharray" "stroke-width" "strokewidth" "fill-opacity" "fillopacity"
   "text-decoration" "textdecoration" "stroke-color" "strokecolor" "stroke" "fill" "color"])

(def ^:private attribute-names
  {"strokewidth" "stroke-width" "strokedasharray" "stroke-dasharray" "fillopacity" "fill-opacity"
   "textdecoration" "text-decoration" "strokecolor" "stroke"})

(defn- parse-style-list
  "{:fill \"#f9f\" ...} of `fill:#f9f,stroke:#333`: the attributes the grammar knows."
  [text]
  (let [pairs (re-seq #"(?i)(stroke-?dasharray|stroke-?width|fill-?opacity|text-?decoration|stroke-?color|stroke|fill|color)\s*[:=]?\s*\"?([^,;\"]*)\"?" text)]
    (into {}
          (keep (fn [[_ attr value]]
                  (let [attr (str/lower-case attr)
                        attr (get attribute-names attr attr)
                        value (str/trim value)]
                    (when (seq value) [(keyword attr) value]))))
          pairs)))

;; ---------------------------------------------------------------------------
;; The graph

(def ^:private empty-graph
  {:direction :td :nodes {} :order [] :edges [] :subgraphs {} :subgraph-order []
   :class-defs {} :node-styles [] :link-styles [] :class-assign [] :stack []})

(defn- merge-node [old new]
  (cond-> (merge old (dissoc new :classes))
    (:classes new) (update :classes (fnil into []) (:classes new))))

(defn- add-node
  "`node` in the graph, kept in the order of first appearance and in the subgraph being read."
  [g {:keys [id] :as node}]
  (let [current (peek (:stack g))
        known? (contains? (:nodes g) id)]
    (-> g
        (update :nodes update id (fn [old] (if old (merge-node old node) (cond-> node current (assoc :subgraph current)))))
        (cond-> (not known?) (update :order conj id)))))

(defn- add-edges [g froms tos link]
  (reduce (fn [g [f t]]
            (update g :edges conj (cond-> {:from (:id f) :to (:id t) :to-end (:to-end link)}
                                    (:text link) (assoc :text (:text link))
                                    (:from-end link) (assoc :from-end (:from-end link))
                                    (:line-style link) (assoc :line-style (:line-style link)))))
          g (for [f froms t tos] [f t])))

(defn- read-statement
  "The graph with the node statement `s` in it, nil when `s` is not one."
  [g s]
  (let [s (str/trim s)]
    (when (seq s)
      (loop [i 0 groups [] links []]
        (let [i (ows s i)]
          (if-let [[nodes j] (read-group s i)]
            (let [k (ows s j)
                  groups (conj groups nodes)]
              (cond
                (= k (count s))
                (let [g (reduce add-node g (mapcat identity groups))
                      g (reduce (fn [g [a b link]] (add-edges g a b link))
                                g (map (fn [[a b] link] [a b link]) (partition 2 1 groups) links))]
                  g)
                :else
                (when-let [[link l] (read-link s k)]
                  (recur (ows s l) groups (conj links link)))))
            nil))))))

(defn- ids [text]
  (->> (str/split text #"[,;\s]+") (remove str/blank?) (map #(str/replace % "\"" ""))))

(defn- read-style-line
  "The graph with the classDef, class, style or linkStyle line `s` in it, or nil."
  [g s]
  (let [s (str/trim s)]
    (or (when-let [[_ names props] (re-find #"(?i)^classDef\s+(\S+)\s+(.*)$" s)]
          (let [style (parse-style-list props)]
            (reduce (fn [g n] (update-in g [:class-defs n] merge style)) g (str/split names #"\s*,\s*"))))
        (when-let [[_ nodes name] (re-find #"(?i)^class\s+(.+?)\s+([a-zA-Z0-9_]+(?:-[a-zA-Z0-9_]+)*)\s*$" s)]
          (update g :class-assign into (map (fn [n] [n name]) (ids nodes))))
        (when-let [[_ targets props] (re-find #"(?i)^linkStyle\s+(\S+)\s+(.*)$" s)]
          (update g :link-styles conj [(ids targets) (parse-style-list props)]))
        (when-let [[_ nodes props] (re-find #"(?i)^style\s+(\S+)\s+(.*)$" s)]
          (update g :node-styles conj [(ids nodes) (parse-style-list props)])))))

(defn- open-subgraph [g header]
  (let [header (str/trim header)
        [_ id label] (re-find #"^([a-zA-Z0-9/_]+)\s*\[(.*)\]$" header)
        id (or id (when-let [m (re-find #"^[a-zA-Z0-9/_]+$" header)] m))
        text (cond label (clean-text label) (seq header) (clean-text header))
        id (or id (str "subgraph_" (count (:subgraph-order g))))
        parent (peek (:stack g))]
    (-> g
        (update :subgraphs assoc id (cond-> {:id id :text (or text id)} parent (assoc :parent parent)))
        (update :subgraph-order conj id)
        (update :stack conj id))))

(defn- read-line*
  [g line]
  (let [t (str/trim line)]
    (cond
      (or (str/blank? t) (str/starts-with? t "%%")
          (re-find #"^(click|callback|accTitle|accDescr)\b" t)) g
      (re-find #"^subgraph\b" t) (open-subgraph g (subs t 8))
      (= "end" t) (cond-> g (seq (:stack g)) (update :stack pop))
      (re-find #"^direction\s+(TD|TB|LR|RL|BT)\s*$" t)
      (let [d (directions (second (re-find #"^direction\s+(\w+)" t)))]
        (if-let [sg (peek (:stack g))] (assoc-in g [:subgraphs sg :direction] d) g))
      :else
      (reduce (fn [g statement]
                (or (read-style-line g statement) (read-statement g statement) g))
              g (str/split t #";")))))

(defn parse
  "The graph of the Mermaid flowchart `text`, nil when it is not one or has no
  nodes. Original: X5e."
  [text]
  (when (string? text)
    (let [lines (str/split-lines (strip-fence text))
          lines (drop-while #(or (str/blank? %) (str/starts-with? (str/trim %) "%%")) lines)
          [header & more] lines]
      (when-let [[match dir] (some->> header (re-find #"^\s*(?:graph|flowchart)[ \t]+(TD|TB|LR|RL|BT)"))]
        (let [after (subs header (count match))
              after (str/replace-first after #"^[ \t]*;" "")
              g (reduce read-line* (assoc empty-graph :direction (directions dir)) (cons after more))]
          (when (seq (:order g)) (dissoc g :stack)))))))
