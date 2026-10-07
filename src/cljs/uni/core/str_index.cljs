(ns uni.core.str-index
  "String sort keys (the :idx of content blocks). Keys made in a browser end
  with that browser's site suffix (\"/P3l=/\"), so keys made concurrently in
  two browsers never collide. Original: ql/YEa/UEa (main.js:174401-174459),
  the suffix TEa/OEa and the site id SEa (main.js:174382-174399, 519581).")

(def ^:private site-id-alphabet
  "Characters 1 to y (codes 49-121). Original: xjn."
  (apply str (map char (range 49 122))))

(defn- encode-bytes
  "`bytes` as digits of `alphabet`, leading zero bytes as its first
  character (nil when every byte is zero). Original: QCa."
  [alphabet bytes]
  (let [base (count alphabet)
        leading-zeros (count (take-while zero? bytes))]
    (when (< leading-zeros (count bytes))
      (let [digits (reduce (fn [digits byte]
                             (loop [digits digits i 0 carry byte]
                               (cond
                                 (< i (count digits))
                                 (let [n (+ (bit-shift-left (nth digits i) 8) carry)]
                                   (recur (assoc digits i (mod n base)) (inc i) (quot n base)))
                                 (pos? carry) (recur (conj digits (mod carry base)) (inc i) (quot carry base))
                                 :else digits)))
                           [0] bytes)]
        (apply str (concat (repeat leading-zeros (first alphabet))
                           (map #(nth alphabet %) (rseq digits))))))))

(defn- session-get [k] (try (.getItem js/sessionStorage k) (catch :default _ nil)))
(defn- session-set! [k v] (try (.setItem js/sessionStorage k v) (catch :default _ nil)))

(defonce ^{:doc "This browser tab's site id, kept for the session. Original: SEa."}
  site-id
  (delay
    (or (session-get "whSiteID")
        (let [bytes (js/Uint8Array. 3)]
          (js/crypto.getRandomValues bytes)
          (doto (encode-bytes site-id-alphabet (array-seq bytes)) (some->> (session-set! "whSiteID")))))))

(defn- suffix
  "Original: the PEa atom set by TEa (OEa wraps the id in slashes)."
  []
  (some->> @site-id (#(str "/" % "/"))))

(defn- strip-suffix
  "`key` without the suffix `s`. Original: UEa."
  [key s]
  (if (and s (.endsWith key s)) (subs key 0 (- (count key) (count s))) key))

(def ^:private start "11")

(defn key-between
  "A key between `before` and `after` (either nil for the ends), ending with
  the site suffix. Original: ql/YEa."
  [before after]
  (let [s (suffix)
        after (some-> after (strip-suffix s))]
    (loop [before before after after]
      (let [g (or (some-> before (strip-suffix s)) (if after "0" start))
            k (if (and after (pos? (compare after g))) after "{")
            m (if (.startsWith k (str g "/")) before g)
            ;; Bump the last character that can be bumped, padding with 1s.
            bumped (loop [i (dec (count m))]
                     (when (>= i 0)
                       (let [c (.charCodeAt m i)]
                         (when-not (= c 47)
                           (let [candidate (str (subs m 0 i) (char (inc c)) (apply str (repeat (- (count m) i 1) "1")))]
                             (cond (and (< c 122) (pos? (compare k candidate))) candidate
                                   (pos? i) (recur (dec i))))))))
            d (str (or bumped (str m start)) s)]
        (if (pos? (compare k d))
          d
          (recur (str m "0") after))))))

(defn with-site
  "`base` as a key made in this browser: ending with its site suffix."
  [base]
  (str base (suffix)))
