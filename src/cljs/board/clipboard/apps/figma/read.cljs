(ns board.clipboard.apps.figma.read
  "Reading what FigJam wrote on the clipboard: its HTML has the copied nodes in a `data-buffer` span
  (`<!--(figma)BASE64(/figma)-->`, a kiwi binary) and the file's kind in a `data-metadata` span
  (`<!--(figmeta)BASE64(/figmeta)-->`, JSON with the editorType, which FigJam's is \"figjam\" or none).
  The nodes come as maps, those of connectors with the geometry of their lines.
  Original: board.clipboard.figma (NZb; d6f with b6f; main.js:200126-200158, 270402-270423)."
  (:require [board.clipboard.apps.figma.geometry :as geometry]
            [board.clipboard.apps.figma.kiwi :as kiwi]
            [clojure.string :as str]
            [goog.string :as gstring]))

(def ^:private buffer-start (js/RegExp. "<span\\b[^<>]*?\\bdata-buffer\\s*=\\s*['\"](?:<|&lt;)!--\\(figma\\)" "is"))
(def ^:private metadata (js/RegExp. "<span\\b[^<>]*?\\bdata-metadata\\s*=\\s*['\"](?:<|&lt;)!--\\(figmeta\\)([A-Za-z0-9+/]{1,65536}={0,2})\\(/figmeta\\)" "is"))

(defn- buffers
  "The values of the data-buffer attributes of `html`, their entities read. Original: IZb with Zka."
  [html]
  (let [re (js/RegExp. "<span\\b[^<>]*?\\bdata-buffer\\s*=\\s*(['\"])(.*?)\\1" "gis")]
    (loop [out []]
      (if-let [m (.exec re html)] (recur (conj out (gstring/unescapeEntities (aget m 2)))) out))))

(defn- editor-type-ok?
  "Whether the metadata of the paste says it is FigJam's (or says nothing of it). Original: the editorType
  test of NZb."
  [html]
  (if-let [m (.exec metadata html)]
    (let [json (try (js/atob (aget m 1)) (catch :default _ nil))
          kind (some-> json (->> (re-find #"\"editorType\"\s*:\s*\"([^\"]*)\"")) second)]
      (contains? #{nil "figjam"} kind))
    true))

(defn- encoded
  "{:encoded base64} of the data-buffer of `html`, {:error} when it is not usable, nil when `html` is not
  a paste of FigJam. Original: NZb."
  [html]
  (let [head (subs html 0 (min (count html) 12582912))]
    (when (and (.test buffer-start head) (editor-type-ok? head))
      (if (> (count html) 12582912)
        {:error {:reason :too-large}}
        (let [found (take 2 (filter #(re-find #"^<!--\(figma\)" %) (buffers html)))
              b64 (when (= 1 (count found)) (second (re-find #"^<!--\(figma\)([A-Za-z0-9+/]+={0,2})\(/figma\)-->$" (first found))))]
          (cond (nil? b64) {:error {:reason :invalid-envelope}}
                (> (count b64) 11534336) {:error {:reason :too-large}}
                :else {:encoded b64}))))))

(defn- bytes-of [b64]
  (let [bin (js/atob b64) out (js/Uint8Array. (.-length bin))]
    (dotimes [i (.-length bin)] (aset out i (.charCodeAt bin i)))
    out))

(def ^:private heavy-keys
  "What a node carries that is not read from it (the text and symbol layouts Figma derives, vector data)."
  #{"derivedTextData" "derivedSymbolData" "derivedSymbolDataLayoutVersion" "vectorData" "maxSize" "derivedImmutableFrameData"})

(defn- clj
  "The JS value `v` as maps with keyword keys and vectors, the keys `skip` left out at the top; bytes stay.
  Original: b6f."
  ([v] (clj v nil))
  ([v skip]
   (cond (array? v) (mapv #(clj % nil) v)
         (and (some? v) (identical? js/Object (.-constructor v)))
         (persistent! (reduce (fn [m k] (if (contains? skip k) m (assoc! m (keyword k) (clj (aget v k) nil)))) (transient {}) (js/Object.keys v)))
         :else v)))

(defn- node
  "The node (a JS object of the message) as a map, a connector's with its :figma/connector-geometry and a
  pen or highlighter drawing's with its :figma/freehand-geometry. Original: d6f."
  [^js n blobs budget]
  (let [m (clj n heavy-keys)
        g (when (= "CONNECTOR" (.-type n)) (geometry/connector-geometry (js->clj n :keywordize-keys true) blobs))
        f (geometry/freehand-geometry n blobs budget)]
    (cond-> m g (assoc :figma/connector-geometry g) f (assoc :figma/freehand-geometry f))))

(def error-of
  "The {:reason} of an exception thrown while reading or converting FigJam's paste, nil for any other."
  kiwi/error-of)

(defn read-clip
  "What `clip` ({:text :html}) holds of FigJam: {:payload {:nodeChanges :clipboardSelectionRegions} :fingerprint},
  {:error {:reason}} for a paste that is FigJam's but can't be used, nil for any other (a Figma design
  too). Original: NZb with d6f."
  [{:keys [html]}]
  (when (string? html)
    (when-let [{:keys [encoded error] :as found} (encoded html)]
      (if error
        found
        (try
          (let [^js message (kiwi/decode (bytes-of encoded))]
            (when (= "WHITEBOARD" (.-pasteEditorType message))
              (let [blobs (.-blobs message)
                    budget (volatile! 200000)]
                {:payload {:nodeChanges (mapv #(node % blobs budget) (array-seq (.-nodeChanges message)))
                           :clipboardSelectionRegions (clj (.-clipboardSelectionRegions message))}
                 :fingerprint (str (hash encoded))})))
          (catch :default e
            {:error {:reason (if (contains? #{:too-large :unsupported-codec :unsupported-version} (:reason (kiwi/error-of e)))
                               (:reason (kiwi/error-of e))
                               :invalid-data)}}))))))
