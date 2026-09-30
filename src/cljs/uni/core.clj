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
  (delay
    (reduce-kv
     (fn [idx cls entries]
       (reduce (fn [idx [variant media decls]]
                 (let [ctx [variant media]
                       decls (mapv (fn [[p v]] [p (normalize-value v)]) decls)]
                   (if (= 1 (count decls))
                     (assoc-in idx [:single (into ctx (first decls))] cls)
                     (update-in idx [:multi ctx] (fnil conj []) [(set decls) cls]))))
               idx entries))
     {} (:classes @table))))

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
          (recur more ctx (conj groups [ctx [[(name k) (normalize-value (value-str v))]]]) extra))))))

(defn- resolve-group [[[variant media :as ctx] decls]]
  (let [{:keys [single multi]} @index]
    (loop [decls decls out []]
      (if-let [[p v :as decl] (first decls)]
        (if-let [cls (get single [variant media p v])]
          (recur (rest decls) (conj out cls))
          (let [remaining (set decls)
                found (some (fn [[ds cls]] (when (and (contains? ds decl) (every? remaining ds)) [ds cls])) (get multi ctx))]
            (if found
              (recur (remove (first found) decls) (conj out (second found)))
              (throw (ex-info (str "No atomic class for " p ": " v
                                   (when variant (str " in " variant)) (when media (str " under " media))
                                   ". Known values for " p ": "
                                   (->> single (keep (fn [[[vv mm pp val] _]] (when (and (= pp p) (= vv variant) (= mm media)) val))) (take 12) (str/join ", ")))
                              {:declaration decl :variant variant :media media})))))
        out))))

(defmacro css [& args]
  (let [[groups extra] (pairs->groups args)
        classes (distinct (concat (mapcat resolve-group groups) extra))
        conflicts (:conflicts @table)
        ;; [key class …]: conflict-bearing classes set their key and clear longhands;
        ;; other classes get a key of their own so they always survive merging.
        pairs (vec (mapcat (fn [cls]
                             (if-let [[key cleared] (get conflicts cls)]
                               (concat (mapcat (fn [k] [k nil]) cleared) [key cls])
                               [(str "class|" cls) cls]))
                           classes))]
    `(uni.core/styled ~(str/join " " classes) ~pairs)))
