(ns board.clipboard.apps.miro.read
  "Reading the widgets Miro wrote on the clipboard: its HTML carries them in a comment of a
  `data-meta` attribute (`<!--(miro-data-v1)BASE64(/miro-data-v1)-->`: JSON of
  {:host \"miro.com\" :version 2 :data {:objects [widget]}} with every byte shifted by 59).
  Original: board.clipboard.miro (t_b with q_b, k_b, e_b; main.js:200233-200340)."
  (:require [goog.string :as gstring]))

(defn- rejection [reason & {:as more}]
  (ex-info "Clipboard import rejected" {::error (merge {:reason reason} more)}))

(defn- decode
  "The text of `b64`: bytes that were shifted up by 59, as UTF-8. Original: Ojb, YZb, ZZb."
  [b64]
  (let [bin (js/atob b64)
        arr (js/Uint8Array. (.-length bin))]
    (dotimes [i (.-length bin)]
      (aset arr i (mod (- (.charCodeAt bin i) 59) 256)))
    (.decode (js/TextDecoder. "utf-8" #js {:fatal true}) arr)))

(defn- shallow?
  "Whether `v` is nested to 32 levels at most. Original: b_b."
  [v depth]
  (and (<= depth 32)
       (cond (map? v) (every? #(shallow? % (inc depth)) (vals v))
             (sequential? v) (every? #(shallow? % (inc depth)) v)
             :else true)))

(defn- parse-json [s]
  (js->clj (js/JSON.parse s) :keywordize-keys true))

(defn- with-style-parsed
  "Widget `r` with the style the JSON of its data holds as text read. Original: e_b."
  [r]
  (let [path (some #(when (string? (get-in r %)) %) [[:widgetData :json :style] [:widget-data :json :style]])]
    (if path
      (assoc-in r path (try (parse-json (get-in r path)) (catch :default _ {})))
      r)))

(defn- checked-payload
  "The decoded JSON `payload` when it is the objects of Miro (version 2). Original: k_b."
  [payload]
  (when-not (shallow? payload 0) (throw (rejection :too-deep :limit 32)))
  (when-not (= "miro.com" (:host payload)) (throw (rejection :invalid-host)))
  (when-not (= 2 (:version payload)) (throw (rejection :unsupported-version)))
  (when-not (sequential? (get-in payload [:data :objects])) (throw (rejection :invalid-objects)))
  (let [payload (update-in payload [:data :objects] #(mapv with-style-parsed %))]
    (when-not (shallow? payload 0) (throw (rejection :too-deep :limit 32)))
    payload))

(defn- read-meta
  "{:payload :fingerprint} of the comment `s` of a data-meta attribute, {:error ..} when it
  is Miro's and can't be read, nil when it isn't Miro's. Original: q_b."
  [s]
  (when (re-find #"(?i)^<!?--\(miro-data-" s)
    (try
      (if-let [[_ b64] (re-find #"<!?--\(miro-data-v1\)([A-Za-z0-9+/]*={0,2})\(/miro-data-v1\)-->" s)]
        (let [text (decode b64)]
          {:payload (checked-payload (parse-json text)) :fingerprint (str (hash text))})
        (throw (rejection :invalid-envelope)))
      (catch :default e
        {:error (or (::error (ex-data e)) {:reason :invalid-data})}))))

(defn- meta-attributes
  "The values of the data-meta attributes of `html`, their entities read. Original: r_b, Zka."
  [html]
  (let [re (js/RegExp. "data-meta\\s*=\\s*(['\"])(.*?)\\1" "gis")]
    (loop [out []]
      (if-let [m (.exec re html)]
        (recur (conj out (gstring/unescapeEntities (aget m 2))))
        out))))

(defn read-clip
  "What `clip` ({:text :html}) holds of Miro widgets: {:payload :fingerprint}, {:error {:reason}}
  for a clipboard that is Miro's but can't be used, nil when it isn't Miro's. Original: t_b."
  [{:keys [html]}]
  (when (string? html)
    (let [found (keep read-meta (meta-attributes html))]
      (or (some-> (first (filter :payload found)) (assoc :source-html html))
          (first (filter :error found))
          (when (re-find #"(?is)data-meta\s*=\s*['\"](?:<|&lt;)!?--\(miro-data-" html)
            {:error {:reason :invalid-envelope}})))))
