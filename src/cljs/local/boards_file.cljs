(ns local.boards-file
  "`.boards` files: the portable form of boards, folders and whole libraries
  (docs/EDITIONS.md, \"Portability\"). A `.boards` file is a zip:

      manifest.json   {\"format\": \"boards/1\", \"scope\", \"title\", \"exported-at\",
                       \"source\", \"items\", \"assets\": [{\"id\", \"type\", \"size\"}]}
      items.ndjson    one item per line: {\"item-id\", \"parent-id\", \"item-type\",
                       \"title\", \"created\", \"data\"}, data in transit-JSON
      assets/<id>     uploaded files

  This namespace holds the shared, side-effect-free parts: a small zip
  writer/reader (stored or deflated entries, through the platform's
  CompressionStream), encoding and decoding `.boards` files and the legacy
  `boards-backup-v1` JSON backups, and the id remapping that makes imports
  copies."
  (:require [app.transit :as transit]
            [clojure.string :as str]
            [goog.object :as gobj]
            [items.model :as model]))

(def format-id "boards/1")
(def legacy-format "boards-backup-v1")

;; ---------------------------------------------------------------------------
;; Bytes

(defn- utf8 ^js [s] (.encode (js/TextEncoder.) s))
(defn- utf8-str [^js bytes] (.decode (js/TextDecoder.) bytes))

(defn- concat-bytes ^js [parts]
  (let [out (js/Uint8Array. (reduce + (map #(.-length ^js %) parts)))]
    (reduce (fn [offset ^js part] (.set out part offset) (+ offset (.-length part))) 0 parts)
    out))

(def ^:private crc-table
  (delay
    (let [table (js/Int32Array. 256)]
      (dotimes [n 256]
        (aset table n (loop [c n k 0]
                        (if (= k 8)
                          c
                          (recur (if (zero? (bit-and c 1))
                                   (unsigned-bit-shift-right c 1)
                                   (bit-xor -306674912 (unsigned-bit-shift-right c 1)))
                                 (inc k))))))
      table)))

(defn crc32
  "CRC-32 (IEEE) of a Uint8Array, as an unsigned number."
  [^js bytes]
  (let [table @crc-table]
    (loop [c -1 i 0]
      (if (< i (.-length bytes))
        (recur (bit-xor (aget table (bit-and (bit-xor c (aget bytes i)) 255)) (unsigned-bit-shift-right c 8))
               (inc i))
        (unsigned-bit-shift-right (bit-xor c -1) 0)))))

(defn- transform
  "Pipes `bytes` through a CompressionStream or DecompressionStream."
  [^js stream bytes]
  (-> (js/Response. (.pipeThrough (.stream (js/Blob. #js [bytes])) stream))
      (.arrayBuffer)
      (.then #(js/Uint8Array. %))))

(defn- deflate [bytes]
  (if (exists? js/CompressionStream)
    (-> (transform (js/CompressionStream. "deflate-raw") bytes)
        (.then (fn [packed] (if (< (.-length packed) (.-length bytes)) [8 packed] [0 bytes])))
        (.catch (fn [_] [0 bytes])))
    (js/Promise.resolve [0 bytes])))

(defn- inflate [bytes]
  (if (exists? js/DecompressionStream)
    (transform (js/DecompressionStream. "deflate-raw") bytes)
    (js/Promise.reject (js/Error. "This browser can't read compressed files"))))

;; ---------------------------------------------------------------------------
;; Zip

(defn- dos-time [^js d]
  [(bit-or (bit-shift-left (.getHours d) 11) (bit-shift-left (.getMinutes d) 5) (quot (.getSeconds d) 2))
   (bit-or (bit-shift-left (- (max 1980 (.getFullYear d)) 1980) 9) (bit-shift-left (inc (.getMonth d)) 5) (.getDate d))])

(defn- header
  "A zip record of little-endian `fields` ([size value] pairs) followed by `tail`."
  [fields & tail]
  (let [size (reduce + (map first fields))
        out (js/Uint8Array. size)
        view (js/DataView. (.-buffer out))]
    (reduce (fn [offset [n v]]
              (case n
                2 (.setUint16 view offset v true)
                4 (.setUint32 view offset v true))
              (+ offset n))
            0 fields)
    (concat-bytes (cons out tail))))

(defn zip
  "A zip archive (Uint8Array) of `entries` [{:name :bytes}], deflating each
  entry when that makes it smaller. Returns a promise."
  [entries]
  (let [[time date] (dos-time (js/Date.))]
    (-> (js/Promise.all (to-array (map (fn [{:keys [bytes]}] (deflate bytes)) entries)))
        (.then
         (fn [packed]
           (let [records (map (fn [{:keys [name bytes]} [method data]]
                                (let [name (utf8 name)]
                                  {:name name :method method :data data :crc (crc32 bytes)
                                   :size (.-length bytes)}))
                              entries packed)
                 common (fn [{:keys [name method data crc size]}]
                          [[2 20] [2 0x0800] [2 method] [2 time] [2 date] [4 crc]
                           [4 (.-length data)] [4 size] [2 (.-length name)] [2 0]])
                 [locals offsets] (reduce (fn [[parts offsets offset] {:keys [name data] :as r}]
                                            (let [local (header (into [[4 0x04034b50]] (common r)) name data)]
                                              [(conj parts local) (conj offsets offset) (+ offset (.-length local))]))
                                          [[] [] 0] records)
                 start (reduce + (map #(.-length ^js %) locals))
                 central (map (fn [{:keys [name] :as r} offset]
                                (header (-> [[4 0x02014b50] [2 20]] (into (common r))
                                            (into [[2 0] [2 0] [2 0] [4 0] [4 offset]]))
                                        name))
                              records offsets)
                 central-size (reduce + (map #(.-length ^js %) central))
                 end (header [[4 0x06054b50] [2 0] [2 0] [2 (count records)] [2 (count records)]
                              [4 central-size] [4 start] [2 0]])]
             (concat-bytes (concat locals central [end]))))))))

(defn zip?
  "Whether `bytes` start like a zip archive."
  [^js bytes]
  (and (>= (.-length bytes) 4) (= 0x50 (aget bytes 0)) (= 0x4b (aget bytes 1))))

(defn unzip
  "The entries of zip archive `bytes`, as a promise of {name Uint8Array}."
  [^js bytes]
  (let [view (js/DataView. (.-buffer bytes) (.-byteOffset bytes) (.-byteLength bytes))
        u16 #(.getUint16 view % true)
        u32 #(.getUint32 view % true)
        end (loop [i (- (.-length bytes) 22)]
              (cond (neg? i) (throw (js/Error. "Not a .boards file (no zip directory)"))
                    (= 0x06054b50 (u32 i)) i
                    :else (recur (dec i))))
        n (u16 (+ end 10))
        entries (loop [i 0 p (u32 (+ end 16)) out []]
                  (if (= i n)
                    out
                    (do (when-not (= 0x02014b50 (u32 p)) (throw (js/Error. "Damaged .boards file")))
                        (let [name-length (u16 (+ p 28))
                              local (u32 (+ p 42))
                              start (+ local 30 (u16 (+ local 26)) (u16 (+ local 28)))]
                          (recur (inc i)
                                 (+ p 46 name-length (u16 (+ p 30)) (u16 (+ p 32)))
                                 (conj out {:name (utf8-str (.subarray bytes (+ p 46) (+ p 46 name-length)))
                                            :method (u16 (+ p 10))
                                            :crc (u32 (+ p 16))
                                            :data (.subarray bytes start (+ start (u32 (+ p 20))))}))))))]
    (-> (js/Promise.all
         (to-array
          (for [{:keys [name method data crc]} entries
                :when (not (str/ends-with? name "/"))]
            (-> (case method
                  0 (js/Promise.resolve (js/Uint8Array. data))
                  8 (inflate data)
                  (js/Promise.reject (js/Error. (str "Unsupported compression in " name))))
                (.then (fn [out]
                         (when-not (= crc (crc32 out)) (throw (js/Error. (str "Damaged entry " name))))
                         [name out]))))))
        (.then #(into {} %)))))

;; ---------------------------------------------------------------------------
;; Items as lines

(defn item->line
  "One items.ndjson line for `item`."
  [item]
  (js/JSON.stringify
   (clj->js (cond-> {"item-id" (str (:item-id item))
                     "parent-id" (some-> (:parent-id item) str)
                     "item-type" (name (:item-type item))
                     "data" (transit/write (:data item {}))}
              (:created item) (assoc "created" (transit/format-date-time (:created item)))
              (#{:file :folder} (:item-type item)) (assoc "title" (model/item-label item))))))

(defn line->item
  "The item of an items.ndjson line."
  [line]
  (let [o (js/JSON.parse line)
        field #(gobj/get o %)]
    (when-not (and (string? (field "item-id")) (string? (field "item-type")))
      (throw (js/Error. "Invalid item in .boards file")))
    (cond-> {:item-id (uuid (field "item-id"))
             :item-type (keyword (field "item-type"))
             :data (if (string? (field "data")) (transit/read (field "data")) {})}
      (field "parent-id") (assoc :parent-id (uuid (field "parent-id")))
      (field "created") (assoc :created (transit/parse-date-time (field "created"))))))

;; ---------------------------------------------------------------------------
;; Files

(defn encode
  "A `.boards` file (promise of a Uint8Array) holding `items` and `assets`
  [{:id :type :bytes}]; `manifest` adds scope, title and source."
  [{:keys [manifest items assets]}]
  (let [manifest (merge {:format format-id :exported-at (.toISOString (js/Date.))}
                        manifest
                        {:items (count items)
                         :assets (mapv (fn [{:keys [id type bytes]}] {:id id :type type :size (.-length bytes)}) assets)})]
    (zip (concat [{:name "manifest.json" :bytes (utf8 (js/JSON.stringify (clj->js manifest) nil 2))}
                  {:name "items.ndjson" :bytes (utf8 (str (str/join "\n" (map item->line items)) "\n"))}]
                 (for [{:keys [id bytes]} assets] {:name (str "assets/" id) :bytes bytes})))))

(defn- base64->bytes [data]
  (js/Uint8Array.from (js/atob data) #(.charCodeAt % 0)))

(defn- decode-legacy
  "A `boards-backup-v1` JSON backup: the library snapshot and base64 assets."
  [^js backup]
  (when-not (and (string? (.-format backup)) (str/ends-with? (.-format backup) "-backup-v1")
                 (array? (.-assets backup)) (some-> (.-document backup) .-data string?))
    (throw (js/Error. "Unrecognized backup")))
  {:manifest {:format (.-format backup) :scope "library"}
   :items (vec (transit/read (.. backup -document -data)))
   :assets (vec (for [^js a (.-assets backup)]
                  {:id (.-id a) :type (.-type a) :bytes (base64->bytes (.-data a))}))})

(defn decode
  "The contents of a `.boards` file or a legacy JSON backup (Uint8Array), as
  a promise of {:manifest :items :assets [{:id :type :bytes}]}."
  [^js bytes]
  (if-not (zip? bytes)
    (js/Promise.resolve (decode-legacy (try (js/JSON.parse (utf8-str bytes))
                                            (catch :default _ (throw (js/Error. "Not a .boards file"))))))
    (-> (unzip bytes)
        (.then (fn [entries]
                 (let [manifest (some-> (get entries "manifest.json") utf8-str js/JSON.parse (js->clj :keywordize-keys true))]
                   (when-not (= format-id (:format manifest))
                     (throw (js/Error. (str "Unsupported .boards format " (pr-str (:format manifest))))))
                   {:manifest manifest
                    :items (->> (str/split-lines (some-> (get entries "items.ndjson") utf8-str))
                                (remove str/blank?)
                                (mapv line->item))
                    :assets (vec (for [{:keys [id type]} (:assets manifest)
                                       :let [bytes (get entries (str "assets/" id))]
                                       :when bytes]
                                   {:id id :type type :bytes bytes}))}))))))

;; ---------------------------------------------------------------------------
;; Import as copies

(def ^:private uuid-re #"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

(def library-item-types
  "Item types that make up a library itself, never imported."
  #{:workspace :section :trash :user-item})

(defn content-items
  "Items worth importing: no library structure, nothing deleted or in the
  trash, and nothing below those."
  [items]
  (let [skip? #(or (= :trash (:item-type %)) (:deleted %) (some? (get-in % [:data :removed])))
        skipped (set (map :item-id (filter skip? items)))
        by-parent (group-by :parent-id items)
        dropped (loop [frontier skipped dropped skipped]
                  (let [found (remove dropped (map :item-id (mapcat by-parent frontier)))]
                    (if (empty? found) dropped (recur found (into dropped found)))))]
    (vec (remove #(or (dropped (:item-id %)) (library-item-types (:item-type %))) items))))

(defn remap
  "Copies of `items` and `assets` with fresh ids: every item id and asset id
  in the file, wherever it appears (item ids, parent ids, references inside
  data such as connector ends and task containers, asset URLs), is replaced.
  Returns {:items :assets :roots}, roots being the copied items whose parent
  isn't in the file."
  [items assets]
  (let [asset-uuid #(re-find uuid-re (str %))
        ids (into (set (map (comp str/lower-case str :item-id) items))
                  (keep (comp #(some-> % str/lower-case) asset-uuid :id) assets))
        fresh (into {} (map (fn [id] [id (str (random-uuid))])) ids)
        swap-ids #(str/replace % uuid-re (fn [m] (get fresh (str/lower-case m) m)))
        items (mapv (fn [item] (transit/read (swap-ids (transit/write item)))) items)
        in-file (set (map :item-id items))]
    {:items items
     :assets (mapv #(update % :id swap-ids) assets)
     :roots (filterv #(not (in-file (:parent-id %))) items)}))

(def ^:private asset-url-re
  #"(?:https?://[^/\"\\\s]+)?(?:/local)?/assets/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?:\.[\w-]+)?)")

(defn local-asset-urls
  "`items` with the URLs of the file's `assets` (a server's
  `https://host/assets/<id>`, or `/assets/<id>`) as the local library keeps
  them: `/local/assets/<id>`. Files exported by a Boards server refer to
  their uploads by the server's URLs."
  [items assets]
  (let [ids (set (map (comp str/lower-case :id) assets))]
    (if (empty? ids)
      items
      (mapv (fn [item]
              (let [text (transit/write item)
                    out (str/replace text asset-url-re
                                     (fn [[url id]] (if (ids (str/lower-case id)) (str "/local/assets/" id) url)))]
                (if (= out text) item (transit/read out))))
            items))))

(defn file-name
  "A file name for an export titled `title`."
  [title]
  (let [clean (-> (str title) (str/replace #"[\\/:*?\"<>|\u0000-\u001f]+" " ") str/trim)]
    (str (if (str/blank? clean) "Boards" (subs clean 0 (min 100 (count clean)))) ".boards")))
