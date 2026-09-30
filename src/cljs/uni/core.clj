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
                    (reduce-kv (fn [m k es]
                                 ;; most used; ties go to the smallest class name (tools/css-table.mjs agrees)
                                 (assoc m k (:cls (first (sort-by (juxt #(- (get usage (:cls %) 0)) :cls) es)))))
                               {}))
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

(defn- variant-context
  "Splits a variant key into [variant media]: at-rules come first, and the
  variant starts at the first & or . outside parentheses, e.g.
  \"@media (resolution<2x) &:focus-visible:not([disabled])\"."
  [k]
  (if (str/starts-with? k "@")
    (loop [i 0 depth 0]
      (cond
        (>= i (count k)) [nil k]
        :else (let [c (nth k i)]
                (cond
                  (= c \() (recur (inc i) (inc depth))
                  (= c \)) (recur (inc i) (dec depth))
                  (and (zero? depth) (= c \space) (< (inc i) (count k)) (#{\& \.} (nth k (inc i))))
                  [(subs k (inc i)) (subs k 0 i)]
                  :else (recur (inc i) depth)))))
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
      (and (string? (first args)) (or (empty? (rest args)) (string? (second args)) (not (re-find #"&|^@" (first args)))))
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
  "Classes for one variant group, in declaration order: the pinned class
  covering a declaration if any, otherwise its default atomic class."
  [[[variant media] decls] pins]
  (let [{:keys [single]} @index]
    (loop [decls decls out []]
      (if-let [[p v] (first decls)]
        (if-let [cls (let [k [variant media p v] pinned (get @pins k)]
                       ;; Each pin covers one occurrence; a repeated declaration falls back to the default.
                       (if pinned (do (vswap! pins dissoc k) pinned) (get single k)))]
          (recur (rest decls) (conj out cls))
          (throw (ex-info (str "No atomic class for " p ": " v
                               (when variant (str " in " variant)) (when media (str " under " media))
                               ". Known values for " p ": "
                               (->> single (keep (fn [[[vv mm pp val] _]] (when (and (= pp p) (= vv variant) (= mm media)) val))) (take 12) (str/join ", "))
                               ". Pin a named style group by adding its class, e.g. \"us-…\".")
                          {:declaration [p v] :variant variant :media media})))
        out))))

(defn- apply-pins
  "Trailing \"us-…\" strings pin classes: every declaration a pinned class
  declares uses that class instead of the default atomic one. This is how
  duplicate atomic classes and the original's named style groups (one class,
  several declarations or rules) are selected. Returns [extra pins-by-decl]."
  [extra]
  (let [extra (mapcat #(str/split % #"\s+") extra)
        classes (:classes @table)
        pins (into {} (for [cls extra
                            [variant media decls] (get classes cls)
                            [p v] decls]
                        [[variant media p (normalize-value v)] cls]))]
    [(remove (set (vals pins)) extra) pins]))

(defmacro css [& args]
  (let [[groups extra] (pairs->groups args)
        [extra pins] (apply-pins extra)
        pins (volatile! pins)
        classes (distinct (concat (vec (mapcat #(resolve-group % pins) groups)) extra))
        conflicts (:conflicts @table)
        ;; [key class …]: conflict-bearing classes set their key and clear longhands;
        ;; other classes get a key of their own so they always survive merging.
        pairs (vec (mapcat (fn [cls]
                             (if-let [[key cleared] (get conflicts cls)]
                               (concat (mapcat (fn [k] [k nil]) cleared) [key cls])
                               [(str "class|" cls) cls]))
                           classes))]
    `(uni.core/styled ~(str/join " " classes) ~pairs)))
