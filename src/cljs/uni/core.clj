(ns uni.core
  "Compile-time half of the atomic CSS system.

  (css :display :flex :align-items :center \"&:hover\" {:color (v :fg-strong)})

  resolves each declaration to the original stylesheet's atomic class
  (us-<hash>) at compile time, using the table generated from that
  stylesheet (uni/classes.edn), so the original CSS applies unchanged. A
  declaration without a class in the table is a compile error.

  Arguments are property/value pairs in order (order sets the class order in
  the DOM, like the original). A string key starting with & or @media, or
  containing &, holds a nested map of declarations for that variant, e.g.
  \"&:hover\", \".us-ba667637:hover &\", \"@media (hover:hover) &:hover\".
  Values: keywords (:flex), numbers (500), strings (\"18px\"), or (v :token)
  for a theme variable. Trailing strings are extra class names."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- load-table []
  (edn/read-string (slurp (io/resource "uni/classes.edn"))))

(def ^:private table (delay (load-table)))

(defn- normalize-value [v]
  ;; The stylesheet is minified: 0.3 is written .3
  (str/replace v #"(^|[\s(,])(-?)0\.(\d)" "$1$2.$3"))

(def ^:private index
  "Lookup tables built from the stylesheet:
    :single  [variant media prop value] -> the atomic class for one declaration
             (if several classes declare the same, the one the original used most)
    :multi   [variant media] -> [[decl-set class] …] for named style groups
    :whole   #{[variant media prop value] …} -> class, for classes with several rules"
  (delay
    (let [usage (:usage @table)
          entries (for [[cls rules] (:classes @table)
                        [variant media decls] rules]
                    {:cls cls :ctx [variant media] :decls (mapv (fn [[p v]] [p (normalize-value v)]) decls)
                     :atomic? (and (= 1 (count rules)) (= 1 (count decls)))})
          by-class (group-by :cls entries)]
      {:single (->> entries
                    (filter :atomic?)
                    (group-by (fn [{:keys [ctx decls]}] (into ctx (first decls))))
                    (reduce-kv (fn [m k es] (assoc m k (:cls (apply max-key #(get usage (:cls %) 0) (reverse es))))) {}))
       :multi (->> entries
                   (filter #(and (= 1 (count (by-class (:cls %)))) (> (count (:decls %)) 1)))
                   (reduce (fn [m {:keys [cls ctx decls]}] (update m ctx (fnil conj []) [(set decls) cls])) {}))
       ;; decl-set -> "us-a us-b": class lists the original registered together
       :compounds (->> (:compounds @table)
                       (keep (fn [classes]
                               (let [cs (str/split classes #" ")
                                     es (mapcat by-class cs)]
                                 (when (every? #(and (:atomic? %) (= [nil nil] (:ctx %))) es)
                                   [(set (map (comp first :decls) es)) cs]))))
                       (sort-by (comp - count first)))
       :whole (->> by-class
                   (filter (fn [[_ es]] (> (count es) 1)))
                   (reduce (fn [m [cls es]]
                             (assoc m (set (for [{:keys [ctx decls]} es d decls] (into ctx d))) cls))
                           {}))})))

(defn- token-var [token]
  (let [token (name token)]
    (if-let [prop (get-in @table [:tokens token])]
      (str "var(" prop ")")
      (throw (ex-info (str "Unknown theme token " token) {:token token})))))

(defn- expand-tokens-in-string
  "var(--name) in a written value refers to the theme token of that name."
  [s]
  (str/replace s #"var\(--([\w-]+)\)"
               (fn [[whole n]] (if (get-in @table [:tokens n]) (token-var n) whole))))

(defn- value-str [v]
  (cond
    (keyword? v) (name v)
    (number? v) (str v)
    (string? v) (expand-tokens-in-string v)
    (and (seq? v) (= 'v (first v))) (token-var (second v))
    :else (throw (ex-info (str "css values must be literals, got " (pr-str v)) {:value v}))))

(defn- variant-context [k]
  (if-let [[_ media variant] (re-matches #"(@media [^&]+?)(?:\s+(.+))?" k)]
    [variant media]
    [k nil]))

(defn- add-decl
  "Appends a declaration, extending the last group when it has the same context."
  [groups ctx decl]
  (if (= ctx (first (peek groups)))
    (conj (pop groups) [ctx (conj (second (peek groups)) decl)])
    (conj groups [ctx [decl]])))

(defn- pairs->groups
  "Flattens args into [[ctx [[prop value] …]] …] in order."
  [args]
  (loop [args args ctx [nil nil] groups [] extra []]
    (cond
      (empty? args) [groups extra]
      (and (string? (first args)) (or (empty? (rest args)) (string? (second args)) (not (re-find #"&|^@media" (first args)))))
      (recur (rest args) ctx groups (conj extra (first args)))
      (map? (first args)) (recur (concat (mapcat identity (first args)) (rest args)) ctx groups extra)
      :else
      (let [[k v & more] args]
        (if (and (string? k) (or (map? v) (vector? v)))
          (let [[sub-groups sub-extra] (pairs->groups (if (map? v) (mapcat identity v) v))
                vctx (variant-context k)]
            (recur more ctx (into groups (map (fn [[_ decls]] [vctx decls]) sub-groups)) (into extra sub-extra)))
          (recur more ctx (add-decl groups ctx [(name k) (normalize-value (value-str v))]) extra))))))

(defn- resolve-group
  "Classes for one variant group, in declaration order. If the group's
  declarations are exactly those of an original named style group (a class
  with several declarations), that class is used; otherwise each declaration
  maps to its atomic class, falling back to a named group that covers it."
  [[[variant media :as ctx] decls]]
  (let [{:keys [single multi]} @index
        whole (set decls)
        exact (some (fn [[ds cls]] (when (= ds whole) cls)) (get multi ctx))]
    (if (and exact (> (count decls) 1))
      [exact]
      (loop [decls decls out []]
        (if-let [[p v :as decl] (first decls)]
          (if-let [compound (when (= ctx [nil nil])
                              (let [remaining (set decls)]
                                (some (fn [[ds cs]] (when (and (contains? ds decl) (every? remaining ds)) [ds cs]))
                                      (:compounds @index))))]
            (recur (remove (first compound) decls) (into out (second compound)))
          (if-let [cls (get single [variant media p v])]
            (recur (rest decls) (conj out cls))
            (let [remaining (set decls)
                  group (some (fn [[ds cls]] (when (and (contains? ds decl) (every? remaining ds)) [ds cls])) (get multi ctx))]
              (if group
                (recur (remove (first group) decls) (conj out (second group)))
                (throw (ex-info (str "No atomic class for " p ": " v
                                     (when variant (str " in " variant)) (when media (str " under " media))
                                     ". Known values for " p ": "
                                     (->> single (keep (fn [[[vv mm pp val] _]] (when (and (= pp p) (= vv variant) (= mm media)) val))) (take 12) (str/join ", ")))
                                {:declaration decl :variant variant :media media}))))))
          out)))))

(defmacro css [& args]
  (let [[groups extra] (pairs->groups args)
        all-decls (set (for [[ctx decls] groups d decls] (into ctx d)))
        whole (get (:whole @index) all-decls)
        classes (distinct (concat (if whole [whole] (mapcat resolve-group groups)) extra))
        conflicts (:conflicts @table)
        ;; [key class …]: conflict-bearing classes set their key and clear longhands;
        ;; other classes get a key of their own so they always survive merging.
        pairs (vec (mapcat (fn [cls]
                             (if-let [[key cleared] (get conflicts cls)]
                               (concat (mapcat (fn [k] [k nil]) cleared) [key cls])
                               [(str "class|" cls) cls]))
                           classes))]
    `(uni.core/styled ~(str/join " " classes) ~pairs)))
