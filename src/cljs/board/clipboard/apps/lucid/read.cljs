(ns board.clipboard.apps.lucid.read
  "Reading what Lucidchart wrote on the clipboard: its HTML has a span whose `data-lucid-type`
  is \"application/vnd.lucid.chart.objects\" and whose `data-lucid-content` is the chart's
  objects as JSON ({\"Objects\": [...] \"Elements\": {...}}).
  Original: board.clipboard.lucid (TZb, and the start of LSf; main.js:200163-200190, 263589)."
  (:require [clojure.string :as str]
            [goog.string :as gstring]))

(def ^:private lucid-type "application/vnd.lucid.chart.objects")

(defn- attribute
  "The value of attribute `name` in `s`, its entities read, nil without. Original: OZb."
  [s name]
  (let [re (js/RegExp. (str "\\b" name "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')") "i")]
    (when-let [m (.exec re s)]
      (gstring/unescapeEntities (or (aget m 1) (aget m 2))))))

(defn- spans
  "The opening span tags of `html`."
  [html]
  (let [re (js/RegExp. "<span\\b[^<>]*>" "gi")]
    (loop [out []]
      (if-let [m (.exec re html)] (recur (conj out (aget m 0))) out))))

(defn read-clip
  "What `clip` ({:text :html}) holds of Lucidchart objects: {:content json-text}, nil when it
  holds none, {:error {:reason}} for a Lucid clipboard that can't be used. Original: TZb."
  [{:keys [html]}]
  (when (and (string? html)
             (= lucid-type (attribute (subs html 0 (min 2048 (count html))) "data-lucid-type")))
    (if (> (count html) 16777216)
      {:error {:reason :too-large}}
      (let [content (some-> (some #(when (re-find #"(?i)\bdata-lucid-type\s*=" %) %) (spans html))
                            (attribute "data-lucid-content")
                            str/trim)]
        (if (and content (str/starts-with? content "{"))
          {:content content}
          {:error {:reason :invalid-envelope}})))))

(defn- deep-enough?
  "Whether `v` is nested to 64 levels at most. Original: AFf."
  [v depth]
  (and (<= depth 64)
       (cond (map? v) (every? #(deep-enough? % (inc depth)) (vals v))
             (sequential? v) (every? #(deep-enough? % (inc depth)) v)
             :else true)))

(defn reject!
  "Throws the rejection of a chart for `reason` (and `more` of it)."
  ([reason] (reject! reason nil))
  ([reason more] (throw (ex-info "Lucid import rejected" {::error (merge {:reason reason} more)}))))

(defn parse
  "The chart of the JSON `content`: a map with keywords for keys. Throws {::error {:reason}} when it
  is not JSON or too deep. Original: LSf."
  [content]
  (let [data (try (js->clj (js/JSON.parse content) :keywordize-keys true)
                  (catch :default _ (reject! :invalid-data)))]
    (when-not (deep-enough? data 0) (reject! :too-deep {:limit 64}))
    data))

(defn error-of
  "The {:reason} an exception from `parse` or the conversion carries, nil for any other."
  [e]
  (::error (ex-data e)))

(defn numbered
  "The numbers the names of `props` have after `prefix` (\"Field\" in Field1, Field2), in order. Original: pGf."
  [props prefix]
  (->> (keys props)
       (keep #(some-> (re-matches (re-pattern (str prefix "(\\d+)")) (name %)) second (js/parseInt 10)))
       distinct sort))
