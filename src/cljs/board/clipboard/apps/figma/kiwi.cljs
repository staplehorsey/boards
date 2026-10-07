(ns board.clipboard.apps.figma.kiwi
  "Reading what Figma and FigJam copy: a `fig-kiwi` binary (a header, a kiwi schema and a kiwi message,
  each compressed with deflate or zstd) as a JS object, its enums as the names the schema gives them.
  The schema travels in the binary. Original: Q5f with I5f, K5f, M5f, P5f, L5f and the readers around
  them (main.js:269994-270247)."
  (:require ["fzstd" :as fzstd]
            ["pako" :as pako]))

(defn reject!
  "Throws the rejection of a clipboard for `reason`."
  [reason]
  (throw (ex-info "Clipboard import rejected" {::error {:reason reason}})))

(defn error-of
  "The {:reason} of an exception thrown by this namespace, nil for any other."
  [e]
  (::error (ex-data e)))

(defn- invalid! [] (reject! :invalid-data))

;; ---------------------------------------------------------------------------
;; The reader

(defn- reader [^js bytes]
  #js {:bytes bytes :view (js/DataView. (.-buffer bytes) (.-byteOffset bytes) (.-byteLength bytes)) :pos 0 :values 0 :qo 0})

(defn- byte! [^js r]
  (when-not (< (.-pos r) (.. r -bytes -length)) (invalid!))
  (let [b (aget (.-bytes r) (.-pos r))]
    (set! (.-pos r) (inc (.-pos r)))
    b))

(defn- uint32! [^js r]
  (when-not (<= 4 (- (.. r -bytes -length) (.-pos r))) (invalid!))
  (let [v (.getUint32 (.-view r) (.-pos r) true)]
    (set! (.-pos r) (+ 4 (.-pos r)))
    v))

(defn- take! [^js r n]
  (when-not (and (js/Number.isSafeInteger n) (<= 0 n (- (.. r -bytes -length) (.-pos r)))) (invalid!))
  (let [from (.-pos r)]
    (set! (.-pos r) (+ from n))
    (.subarray (.-bytes r) from (.-pos r))))

(defn- finish! [^js r]
  (when-not (= (.-pos r) (.. r -bytes -length)) (invalid!)))

(defn- varuint!
  "A variable length unsigned integer of 32 bits at most. Original: D5f."
  [^js r]
  (loop [shift 0 total 0 scale 1]
    (when (= 5 shift) (invalid!))
    (let [b (byte! r)
          total (+ total (* (bit-and b 127) scale))]
      (when (> total 4294967295) (invalid!))
      (if (zero? (bit-and b 128))
        total
        (recur (inc shift) total (* scale 128))))))

(defn- varint!
  "A zigzag variable length integer. Original: E5f."
  [^js r]
  (let [v (varuint! r)]
    (if (= 1 (bit-and v 1)) (- -1 (js/Math.floor (/ v 2))) (/ v 2))))

(defn- varint64!
  "A 64 bit variable length integer as a string of its digits (`signed?`: zigzag). Original: z5f."
  [^js r signed?]
  (loop [shift 0 total (js/BigInt 0) scale (js/BigInt 1)]
    (let [b (byte! r)
          total (+ total (* (js/BigInt (if (= shift 8) b (bit-and b 127))) scale))]
      (if (or (= shift 8) (zero? (bit-and b 128)))
        (str (cond (not signed?) total
                   (= 1 (js/Number (js/BigInt.asUintN 1 total))) (- (/ (+ total (js/BigInt 1)) (js/BigInt 2)))
                   :else (/ total (js/BigInt 2))))
        (recur (inc shift) total (* scale (js/BigInt 128)))))))

(def ^:private text-decoder (js/TextDecoder. "utf-8" #js {:fatal true}))

(defn- cstring!
  "A text that ends with a zero byte. Original: C5f."
  [^js r]
  (let [end (.indexOf (.-bytes r) 0 (.-pos r))]
    (when (neg? end) (invalid!))
    (let [b (take! r (- (inc end) (.-pos r)))]
      (.decode text-decoder (.subarray b 0 (dec (.-length b)))))))

(def ^:private float-view (js/DataView. (js/ArrayBuffer. 4)))

(defn- float!
  "A float: 0 is a byte, else its bits turned a byte round. Original: the float case of P5f."
  [^js r]
  (if (zero? (aget (.-bytes r) (.-pos r)))
    (do (byte! r) 0)
    (let [m (uint32! r)]
      (.setUint32 float-view 0 (unsigned-bit-shift-right (bit-or (bit-shift-left m 23) (unsigned-bit-shift-right m 9)) 0) true)
      (.getFloat32 float-view 0 true))))

;; ---------------------------------------------------------------------------
;; Compression

(def ^:private zstd-magic 4247762216)

(defn- inflate
  "`bytes` decompressed (deflate without a header, or zstd), at most `limit` long. Original: K5f."
  [^js bytes limit]
  (let [chunks (array)
        total (volatile! 0)
        take-chunk (fn [^js chunk]
                     (vswap! total + (.-length chunk))
                     (when (> @total limit) (reject! :too-large))
                     (.push chunks (.slice chunk)))]
    (if (and (>= (.-length bytes) 4)
             (= zstd-magic (.getUint32 (js/DataView. (.-buffer bytes) (.-byteOffset bytes) 4) 0 true)))
      (let [d (fzstd/Decompress. (fn [chunk final?] (take-chunk chunk) final?))]
        (.push d bytes true))
      (let [d (pako/Inflate. #js {:raw true :chunkSize 16384})]
        (set! (.-onData d) take-chunk)
        (.push d bytes true)
        (when (or (not= 0 (.-err d)) (not (.-ended d)) (not= 0 (.. d -strm -avail_in))) (invalid!))))
    (let [out (js/Uint8Array. @total)]
      (loop [i 0 at 0]
        (when (< i (.-length chunks))
          (.set out (aget chunks i) at)
          (recur (inc i) (+ at (.-length (aget chunks i))))))
      out)))

;; ---------------------------------------------------------------------------
;; The schema

(defn- checked-name [s]
  (when (or (not (re-find #"^[A-Za-z_][A-Za-z_0-9]*$" s)) (contains? #{"prototype" "__proto__" "constructor"} s)) (invalid!))
  s)

(defn- read-schema
  "The definitions of a kiwi schema: [{:name :kind (0 enum, 1 struct, 2 message) :fields [{:name :type
  :array? :id}] :by-id}]. Original: M5f."
  [^js bytes]
  (let [r (reader bytes)
        n (varuint! r)]
    (when (zero? n) (invalid!))
    (when (> n 4096) (reject! :too-large))
    (loop [i 0 defs [] names #{} fields-total 0]
      (if (< i n)
        (let [name (checked-name (cstring! r))
              kind (byte! r)
              nfields (varuint! r)
              fields-total (+ fields-total nfields)]
          (when (> fields-total 65536) (reject! :too-large))
          (when (or (> kind 2) (contains? names name)) (invalid!))
          (let [fields (loop [j 0 out [] ids #{} fnames #{}]
                         (if (< j nfields)
                           (let [fname (checked-name (cstring! r))
                                 type (varint! r)
                                 array? (not (zero? (byte! r)))
                                 id (varuint! r)]
                             (when (or (contains? ids id) (contains? fnames fname) (and (= 2 kind) (zero? id))) (invalid!))
                             (when (and (not= 0 kind) (or (< type -8) (>= type n))) (invalid!))
                             (recur (inc j) (conj out {:name fname :type type :array? array? :id id}) (conj ids id) (conj fnames fname)))
                           out))]
            (recur (inc i) (conj defs {:name name :kind kind :fields fields :by-id (into {} (map (juxt :id identity)) fields)})
                   (conj names name) fields-total)))
        (do (finish! r) defs)))))

;; ---------------------------------------------------------------------------
;; The message

(defn- read-message
  "The message of `bytes` (a `Message` of the schema `defs`) as a JS object. Original: P5f."
  [^js bytes defs]
  (let [r (reader bytes)
        defs (vec defs)]
    (letfn [(field! [{:keys [type array? name]} depth]
              (if-not array?
                (value! type (inc depth))
                (let [n (varuint! r)]
                  (if (= -2 type)
                    (take! r n)
                    (do (when (or (> n 250000) (> n (- 12000000 (.-values r))) (and (= "nodeChanges" name) (> n 20000))) (reject! :too-large))
                        (let [out (array)]
                          (dotimes [_ n] (.push out (value! type (inc depth))))
                          out))))))
            (value! [type depth]
              (set! (.-values r) (inc (.-values r)))
              (when (or (> (.-values r) 12000000) (> depth 64)) (reject! :too-large))
              (if (neg? type)
                (case type
                  -1 (not (zero? (byte! r)))
                  -2 (byte! r)
                  -3 (varint! r)
                  -4 (varuint! r)
                  -5 (float! r)
                  -6 (cstring! r)
                  -7 (varint64! r true)
                  -8 (varint64! r false)
                  (invalid!))
                (let [{:keys [kind fields by-id]} (or (get defs type) (invalid!))]
                  (case (int kind)
                    0 (let [v (varuint! r)] (if-let [f (get by-id v)] (:name f) v))
                    1 (let [o (js-obj) start (.-pos r)]
                        (doseq [f fields] (aset o (:name f) (field! f depth)))
                        (when (= start (.-pos r))
                          (set! (.-qo r) (inc (.-qo r)))
                          (when (> (.-qo r) 100000) (reject! :too-large)))
                        o)
                    (let [o (js-obj)]
                      (loop []
                        (let [id (varuint! r)]
                          (when-not (zero? id)
                            (let [f (get by-id id)]
                              (when (or (nil? f) (.call (.. js/Object -prototype -hasOwnProperty) o (:name f))) (invalid!))
                              (aset o (:name f) (field! f depth))
                              (recur)))))
                      o)))))]
      (let [idx (.findIndex (to-array defs) (fn [d] (and (= "Message" (:name d)) (= 2 (:kind d)))))]
        (when (neg? idx) (invalid!))
        (let [m (value! idx 0)]
          (finish! r)
          m)))))

(defn decode
  "The message in the kiwi binary `bytes` (a Uint8Array): a JS object with the nodes a paste of
  FigJam and Figma changes under `nodeChanges`. Throws {:reason} for a binary that can't be used.
  Original: Q5f."
  [^js bytes]
  (when-not (and (instance? js/Uint8Array bytes) (<= (.-length bytes) 8388608)) (reject! :too-large))
  (let [r (reader bytes)
        magic (.decode text-decoder (take! r 8))]
    (when-not (contains? #{"fig-kiwi" "fig-jam."} magic) (reject! :unsupported-version))
    (let [version (uint32! r)]
      (try
        (let [schema (take! r (uint32! r))
              data (take! r (uint32! r))]
          (finish! r)
          (let [^js message (read-message (inflate data 33554432) (read-schema (inflate schema 2097152)))]
            (when-not (and (= "NODE_CHANGES" (.-type message)) (array? (.-nodeChanges message)) (pos? (.. message -nodeChanges -length))) (invalid!))
            message))
        (catch :default e
          (if (and (not (contains? #{101 106} version)) (= :too-large (:reason (error-of e))))
            (reject! :unsupported-version)
            (throw e)))))))
