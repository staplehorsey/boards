(ns items.url.opts
  "The options of an item's URL: what follows the @ of a link,
  /<title>-<short-id>@<options>. The options are a list of their elements
  written as Fressian (the keyword naming the option, then its arguments) and
  read in base58. The view of a link to a board position is :v and its x, y,
  width and height. Original: items.model.url (encode-opt :vw, decode-opt :v,
  opt-param-count 4; zvb writes, Evb reads) with the Fressian writer and
  reader of the original (main.js:192252-193200)."
  (:require [clojure.string :as str]
            [items.model :as model]))

(def ^:private alphabet "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz")

(defn- base58->bytes
  "The bytes of a base58 string (leading 1s are zero bytes), nil when it is not one."
  [s]
  (when (and (string? s) (seq s) (every? #(str/index-of alphabet %) s))
    (let [zeros (count (take-while #(= \1 %) s))
          digits (reduce (fn [bytes c]
                           (loop [bytes bytes i 0 carry (str/index-of alphabet c)]
                             (cond
                               (< i (count bytes))
                               (let [n (+ (* 58 (nth bytes i)) carry)]
                                 (recur (assoc bytes i (bit-and n 255)) (inc i) (bit-shift-right n 8)))
                               (pos? carry) (recur (conj bytes (bit-and carry 255)) (inc i) (bit-shift-right carry 8))
                               :else bytes)))
                         [] s)]
      (into (vec (repeat zeros 0)) (rseq digits)))))

;; ---------------------------------------------------------------------------
;; Writing: a keyword, integers and doubles, in a list of up to seven

(defn- write-int [n]
  (cond
    (<= 0 n 63) [n]
    (<= -2048 n 2047) [(+ 0x50 (bit-shift-right n 8)) (bit-and n 255)]
    (<= -524288 n 524287) [(+ 0x68 (bit-shift-right n 16)) (bit-and (bit-shift-right n 8) 255) (bit-and n 255)]
    :else (throw (js/Error. "number out of range for a URL option"))))

(defn- write-double [x]
  (let [view (js/DataView. (js/ArrayBuffer. 8))]
    (.setFloat64 view 0 x false)
    (into [0xfb] (map #(.getUint8 view %)) (range 8))))

(defn- write-number [n]
  (if (and (integer? n) (<= -524288 n 524287)) (write-int n) (write-double n)))

(defn- write-string [s]
  (let [bytes (vec (js/Array.from (.encode (js/TextEncoder.) s)))]
    (into [(+ 0xda (count bytes))] bytes)))

(defn- write-keyword
  "A keyword is its tag (key), its namespace (nil) and its name, which the
  writer puts in the cache of the stream. Original: the key handler."
  [k]
  (into [0xca 0xf7 0xcd] (write-string (name k))))

(defn encode
  "The base58 of the options `{:vw {:x :y :width :height} :presentation? true}` as the
  original writes them (a list of the elements of each: :v and its four numbers, :p and
  true), nil when there are none."
  [{:keys [vw presentation?]}]
  (let [items (cond-> []
                vw (into (let [{:keys [x y width height]} vw]
                           (into (write-keyword :v) (mapcat write-number) [x y width height])))
                presentation? (into (conj (write-keyword :p) 0xf5)))
        n (+ (if vw 5 0) (if presentation? 2 0))]
    (when (pos? n)
      (model/base58 (into [(+ 0xe4 n)] items)))))

;; ---------------------------------------------------------------------------
;; Reading

(defn- read-int-or-number
  "[value next-index] of the number at `i`, nil when it is not one."
  [bytes i]
  (let [b (nth bytes i nil)]
    (cond
      (nil? b) nil
      (<= 0 b 0x3f) [b (inc i)]
      (<= 0x40 b 0x5f) [(bit-or (bit-shift-left (- b 0x50) 8) (nth bytes (+ i 1))) (+ i 2)]
      (<= 0x60 b 0x6f) [(bit-or (bit-shift-left (- b 0x68) 16) (bit-shift-left (nth bytes (+ i 1)) 8) (nth bytes (+ i 2))) (+ i 3)]
      (= b 0xfb) (let [view (js/DataView. (js/ArrayBuffer. 8))]
                   (dotimes [k 8] (.setUint8 view k (nth bytes (+ i 1 k))))
                   [(.getFloat64 view 0 false) (+ i 9)])
      (= b 0xfc) [0.0 (inc i)]
      (= b 0xfd) [1.0 (inc i)]
      (= b 0xff) [-1 (inc i)]
      :else nil)))

(defn- read-keyword [bytes i]
  ;; key, namespace (nil), name (cached): 0xca 0xf7 0xcd <string>
  (when (and (= 0xca (nth bytes i nil)) (= 0xf7 (nth bytes (+ i 1) nil)) (= 0xcd (nth bytes (+ i 2) nil)))
    (let [b (nth bytes (+ i 3) nil)]
      (when (<= 0xda b 0xe1)
        (let [n (- b 0xda) start (+ i 4)]
          [(keyword (.decode (js/TextDecoder.) (js/Uint8Array. (clj->js (subvec bytes start (+ start n))))))
           (+ start n)])))))

(defn- read-numbers
  "[numbers next-index] of the `n` numbers from `i`, nil if there are not so many."
  [bytes i n]
  (loop [i i vals []]
    (if (= n (count vals))
      [vals i]
      (when-let [[v j] (read-int-or-number bytes i)]
        (recur j (conj vals v))))))

(defn decode
  "The options of a link, {:vw {:x :y :width :height} :presentation? true} (the ones
  this port knows), or nil when it is not a list of options it can read."
  [s]
  (try
    (when-let [bytes (base58->bytes s)]
      (when (<= 0xe4 (first bytes) 0xeb)
        (let [total (- (first bytes) 0xe4)]
          (loop [i 1 left total opts {}]
            (cond
              (zero? left) (not-empty opts)
              :else
              (let [[k j] (read-keyword bytes i)]
                (case k
                  :v (when (>= left 5)
                       (when-let [[[x y w h] j'] (read-numbers bytes j 4)]
                         (recur j' (- left 5) (assoc opts :vw {:x x :y y :width w :height h}))))
                  :p (when (and (>= left 2) (= 0xf5 (nth bytes j nil)))
                       (recur (inc j) (- left 2) (assoc opts :presentation? true)))
                  nil)))))))
    (catch :default _ nil)))
