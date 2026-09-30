(ns uni.core
  "Runtime half of the atomic CSS system (see uni/core.clj for `css`).

  `cx` merges class lists like the original: each `css` result carries, per
  class, the property key it sets (and longhand keys it clears), so a later
  class for the same property replaces an earlier one:

      (cx (css :display :flex) (when hidden? (css :display :none)))"
  (:require-macros [uni.core]))

(defonce ^:private registry (js/Map.))

(defn styled
  "Registers the conflict pairs of a css class string and returns it."
  [classes pairs]
  (when-not (.has registry classes) (.set registry classes pairs))
  classes)

(defn- collect [acc x]
  (cond
    (or (nil? x) (false? x) (= "" x)) acc
    (sequential? x) (reduce collect acc x)
    :else
    (let [s (if (keyword? x) (name x) x)]
      (if-let [pairs (.get registry s)]
        (loop [acc acc i 0]
          (if (< i (count pairs))
            (let [k (nth pairs i) cls (nth pairs (inc i))]
              (recur (cond-> (assoc-in acc [:entries k] cls)
                       cls (-> (update :order conj cls) (update :generated conj cls)))
                     (+ i 2)))
            acc))
        (update acc :order conj s)))))

(defn cx
  "Merges class lists (strings, css results, nested seqs; nil/false skipped)."
  [& classes]
  (let [{:keys [entries order generated]} (reduce collect {:entries {} :order [] :generated #{}} classes)
        surviving (set (vals entries))]
    (loop [order order emitted #{} out []]
      (if-let [k (first order)]
        (if (contains? generated k)
          (if (or (contains? emitted k) (not (contains? surviving k)))
            (recur (rest order) emitted out)
            (recur (rest order) (conj emitted k) (conj out k)))
          (recur (rest order) emitted (conj out k)))
        ;; Register the result like a css result, so a cx of this cx still
        ;; merges per property (the original returns a class-list object).
        (let [keys-of (reduce-kv (fn [m k cls] (if cls (update m cls (fnil conj []) k) m)) {} entries)]
          (styled (.join (to-array out) " ")
                  (into [] (mapcat (fn [c] (if (contains? generated c)
                                             (mapcat (fn [k] [k c]) (keys-of c))
                                             [(str "class|" c) c])))
                        out)))))))
