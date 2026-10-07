(ns page.model
  "A doc as the original stores it, and as the editor works on it.

  Stored: the doc's file item has its title as :title and as :nodes (a map of
  the title's characters, each under a sort key), and every other block of the
  doc is an item of its own (item type :block, parent the doc) whose :data
  has the block's :tag, :idx and attributes and its text as :nodes, a sorted
  map (written as an AVLMap) of one entry per character:

      {\"12/P3l=/\" \"H\", \"13/P3l=/\" \"i\", \"14/P3l=/\" {:tag :b :dep <id>} ...}

  The keys sort the text. A mark is a pair of entries: the open one {:tag :b
  :dep id} (a link's has :href too) before the text it marks and the close one
  {:tag :b :dep id :close id} after it; `dep` is the mark's own id. A line
  break is the one entry {:tag :soft-return}.

  Edited: the editor takes the doc as one content map, {block-id {:tag :idx
  :content [inline nodes] …}}, its first block the title (its id the doc's),
  in the editor's own inline form (editor.core.model.nodes). This namespace
  converts between the two. Original: the page's document (items of type
  :block and the nodes of editor.core.model.nodes, main.js n3)."
  (:require [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [uni.core.str-index :as str-index]))

;; ---------------------------------------------------------------------------
;; Marks as entries

(defn- head->marker
  "The entry that opens (or, with `close?`, closes) mark `head`, of id `dep`."
  [head dep close?]
  (let [[tag attrs] (if (vector? head) head [head nil])]
    (cond-> (merge attrs {:tag tag :dep dep})
      close? (assoc :close dep))))

(defn- marker->head
  "The mark an entry opens: a keyword, or [tag attrs] when it has attributes."
  [marker]
  (let [attrs (dissoc marker :tag :dep :close)]
    (if (seq attrs) [(:tag marker) attrs] (:tag marker))))

(defn- marker? [token] (map? token))
(defn- close? [marker] (contains? marker :close))

(defn- characters
  "The characters of `s`: a letter that takes two UTF-16 units is one."
  [s]
  (vec (js/Array.from s)))

;; ---------------------------------------------------------------------------
;; Content <-> tokens (the entries in order, without their keys)

(defn content->tokens
  "The tokens of inline `content`: a string for each character and a map for
  each opening and closing of a mark."
  [content]
  (let [out (volatile! (transient []))
        stack (volatile! [])]
    (doseq [{:keys [text marks]} (nodes/leaves content)]
      (let [soft? (= :soft-return (peek marks))
            marks (cond-> marks soft? pop)
            n (count (take-while true? (map (fn [{:keys [head]} m] (= head m)) @stack marks)))]
        ;; Close the marks that don't go on, the innermost first.
        (doseq [{:keys [head dep]} (reverse (subvec @stack n))]
          (vswap! out conj! (head->marker head dep true)))
        (vswap! stack subvec 0 n)
        (doseq [head (drop n marks)]
          (let [dep (random-uuid)]
            (vswap! out conj! (head->marker head dep false))
            (vswap! stack conj {:head head :dep dep})))
        ;; A line break is one entry of its own.
        (if soft?
          (vswap! out conj! {:tag :soft-return})
          (doseq [c (characters text)] (vswap! out conj! c)))))
    (doseq [{:keys [head dep]} (reverse @stack)]
      (vswap! out conj! (head->marker head dep true)))
    (persistent! @out)))

(defn tokens->content
  "The inline content of `tokens`."
  [tokens]
  (let [leaves (loop [ts (seq tokens) stack [] leaves []]
                 (if-let [t (first ts)]
                   (cond
                     (and (marker? t) (= :soft-return (:tag t)) (not (contains? t :dep)))
                     (recur (next ts) stack (conj leaves {:text "\n" :marks (conj (mapv :head stack) :soft-return)}))
                     (not (marker? t))
                     (recur (next ts) stack
                            (let [marks (mapv :head stack) l (peek leaves)]
                              (if (and l (= marks (:marks l)))
                                (conj (pop leaves) (update l :text str t))
                                (conj leaves {:text t :marks marks}))))
                     (close? t) (recur (next ts) (filterv #(not= (:dep t) (:dep %)) stack) leaves)
                     :else (recur (next ts) (conj stack {:head (marker->head t) :dep (:dep t)}) leaves))
                   leaves))]
    (nodes/build leaves)))

;; ---------------------------------------------------------------------------
;; Tokens <-> nodes (the entries with their keys)

(defn nodes->tokens
  "The tokens of `nodes` (a map of sort key to entry) in key order."
  [nodes]
  (mapv val (sort-by key nodes)))

(defn- same-token?
  "Whether two tokens are the same character or the same mark opened or
  closed (whatever its id)."
  [a b]
  (if (marker? a)
    (and (marker? b) (= (dissoc a :dep :close) (dissoc b :dep :close)) (= (close? a) (close? b)))
    (= a b)))

(defn- common-prefix [a b] (count (take-while true? (map same-token? a b))))

(defn tokens->nodes
  "The nodes of `tokens` as a sorted map. What `old` (the nodes the text had)
  still has keeps its key and its marks' ids: only the text that changed gets
  new keys, between those of its neighbours."
  [old tokens]
  (let [olds (vec (sort-by key old))
        n (count tokens) m (count olds)
        p (common-prefix (map val olds) tokens)
        s (min (- (min n m) p)
               (count (take-while true? (map same-token? (rseq (mapv val olds)) (rseq tokens)))))
        ;; The ids of the marks that stay.
        kept (concat (map (fn [[_ o] t] [o t]) (take p olds) (take p tokens))
                     (map (fn [[_ o] t] [o t]) (take-last s olds) (take-last s tokens)))
        remap (reduce (fn [r [o t]] (if (and (marker? o) (not (contains? r (:dep t)))) (assoc r (:dep t) (:dep o)) r))
                      {} kept)
        fix (fn [t] (if (and (marker? t) (contains? t :dep))
                      (cond-> (update t :dep #(get remap % %)) (close? t) (as-> t (assoc t :close (:dep t))))
                      t))
        tokens (mapv fix tokens)
        before (some-> (when (pos? p) (nth olds (dec p))) key)
        after (some-> (when (pos? s) (nth olds (- m s))) key)
        fresh (loop [ts (subvec tokens p (- n s)) prev before out []]
                (if-let [t (first ts)]
                  (let [k (str-index/key-between prev after)] (recur (next ts) k (conj out [k t])))
                  out))]
    (into (sorted-map)
          (concat (take p olds) fresh
                  (map (fn [[k _] t] [k t]) (take-last s olds) (take-last s tokens))))))

;; ---------------------------------------------------------------------------
;; Blocks

(defn block->data
  "The :data of the item of `block` (an editor block), whose text had `old`
  nodes."
  [old-nodes block]
  (-> (dissoc block :content)
      (assoc :nodes (tokens->nodes old-nodes (content->tokens (:content block))))))

(defn data->block
  "The editor's block of an item's :data."
  [data]
  (-> (dissoc data :nodes)
      (assoc :content (tokens->content (nodes->tokens (:nodes data))))))

(defn title-nodes
  "The nodes of a doc's title, a plain map of one character each, as the file
  stores them, for `title` text with `old` nodes."
  [old title]
  (into {} (tokens->nodes old (characters (or title "")))))

(defn title-text
  "The text of a title's `nodes`."
  [nodes]
  (str/join (nodes->tokens nodes)))

;; ---------------------------------------------------------------------------
;; Items

(defn block-item
  "The item of block `id` of doc `file` with :data `data`."
  [file id data]
  {:item-id id :parent-id (:item-id file) :item-type :block
   :access (or (:access file) :readwrite) :owned? (if (contains? file :owned?) (:owned? file) true)
   :data data})

(defn empty-block-data
  "The :data of the empty paragraph a doc ends with."
  []
  (block->data nil {:tag :p :idx (str-index/with-site "1") :content []}))

(defn tail-id
  "The id of the empty paragraph an upgrade gives the doc `file-id` that has no
  blocks: made from the doc's id, so every client that upgrades the doc makes
  the same item."
  [file-id]
  (uuid (str "ffffffff" (subs (str file-id) 8))))

(defn page-file? [item]
  (and (= :file (:item-type item)) (= :page (get-in item [:data :file-type]))))

(defn old-page?
  "Whether `item` is a doc that still holds its blocks as :content, as docs
  were saved before they were items."
  [item]
  (and (page-file? item) (contains? (:data item) :content)))

(defn normalize-title
  "A title as the file keeps it in :title: on one line, without the spaces
  around it."
  [s]
  (some-> s (str/replace #"\s*[\r\n]\s*" " ") str/trim))

(defn title-data
  "`data` of a doc's file with the title `text` as its :title, and what was typed
  (`raw`, `text` by default) as its :nodes."
  ([data text] (title-data data text text))
  ([data text raw]
   (cond-> (assoc data :title (or text ""))
     (seq raw) (assoc :nodes (title-nodes (:nodes data) raw))
     (empty? raw) (dissoc :nodes))))

(defn upgrade
  "[file blocks] for the doc `item` that holds :content: the file without it,
  the title in its :nodes, and an item for each other block (the doc ends
  with an empty paragraph, which a new doc has to be given)."
  [item]
  (let [sorted (sort-by (comp str :idx val) (get-in item [:data :content]))
        [_ title] (first sorted)
        title? (= :title (:tag title))
        text (when title? (nodes/text (:content title)))
        rest-blocks (if title? (rest sorted) sorted)
        file (-> item
                 (update :data dissoc :content)
                 (update :data title-data (normalize-title (or text (get-in item [:data :title]))) (or text (get-in item [:data :title]))))
        blocks (if (seq rest-blocks)
                 (mapv (fn [[id b]] (block-item file id (block->data nil b))) rest-blocks)
                 [(block-item file (tail-id (:item-id file)) (empty-block-data))])]
    [file blocks]))
