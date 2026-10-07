(ns board.share.zip
  "A zip archive of stored (uncompressed) files, which is all the frames export
  needs: the images are PNGs already. Original: the JSZip object (bfi) that cfi
  fills with one PNG per frame and saves as a blob.")

(def ^:private crc-table
  (let [t (js/Uint32Array. 256)]
    (dotimes [n 256]
      (loop [c n k 0]
        (if (< k 8)
          (recur (if (odd? c) (bit-xor 0xEDB88320 (unsigned-bit-shift-right c 1)) (unsigned-bit-shift-right c 1)) (inc k))
          (aset t n (unsigned-bit-shift-right c 0)))))
    t))

(defn crc32
  "The CRC-32 of a Uint8Array."
  [^js bytes]
  (let [n (.-length bytes)]
    (loop [i 0 c 0xFFFFFFFF]
      (if (< i n)
        (recur (inc i) (bit-xor (aget crc-table (bit-and (bit-xor c (aget bytes i)) 0xFF)) (unsigned-bit-shift-right c 8)))
        (unsigned-bit-shift-right (bit-xor c 0xFFFFFFFF) 0)))))

(defn- dos-time [^js date]
  [(bit-or (bit-shift-left (.getHours date) 11) (bit-shift-left (.getMinutes date) 5) (quot (.getSeconds date) 2))
   (bit-or (bit-shift-left (max 0 (- (.getFullYear date) 1980)) 9) (bit-shift-left (inc (.getMonth date)) 5) (.getDate date))])

(defn build
  "The bytes (a Uint8Array) of a zip holding `entries`, [[file-name Uint8Array] ...]."
  [entries date]
  (let [enc (js/TextEncoder.)
        [time day] (dos-time date)
        parts (map (fn [[name data]] {:name (.encode enc name) :data data :crc (crc32 data)}) entries)
        local-size (fn [p] (+ 30 (.-length ^js (:name p)) (.-length ^js (:data p))))
        central-size (fn [p] (+ 46 (.-length ^js (:name p))))
        local-total (reduce + (map local-size parts))
        central-total (reduce + (map central-size parts))
        out (js/Uint8Array. (+ local-total central-total 22))
        view (js/DataView. (.-buffer out))
        u16 (fn [pos v] (.setUint16 view pos v true))
        u32 (fn [pos v] (.setUint32 view pos v true))]
    (loop [ps parts pos 0 central local-total]
      (if-let [p (first ps)]
        (let [^js name (:name p) ^js data (:data p) size (.-length data)]
          ;; the local file header (UTF-8 names), then the data
          (u32 pos 0x04034b50) (u16 (+ pos 4) 20) (u16 (+ pos 6) 0x0800) (u16 (+ pos 8) 0)
          (u16 (+ pos 10) time) (u16 (+ pos 12) day) (u32 (+ pos 14) (:crc p))
          (u32 (+ pos 18) size) (u32 (+ pos 22) size) (u16 (+ pos 26) (.-length name)) (u16 (+ pos 28) 0)
          (.set out name (+ pos 30))
          (.set out data (+ pos 30 (.-length name)))
          ;; its entry in the central directory
          (u32 central 0x02014b50) (u16 (+ central 4) 20) (u16 (+ central 6) 20) (u16 (+ central 8) 0x0800)
          (u16 (+ central 10) 0) (u16 (+ central 12) time) (u16 (+ central 14) day) (u32 (+ central 16) (:crc p))
          (u32 (+ central 20) size) (u32 (+ central 24) size) (u16 (+ central 28) (.-length name))
          (u16 (+ central 30) 0) (u16 (+ central 32) 0) (u16 (+ central 34) 0) (u16 (+ central 36) 0)
          (u32 (+ central 38) 0) (u32 (+ central 42) pos)
          (.set out name (+ central 46))
          (recur (next ps) (+ pos (local-size p)) (+ central (central-size p))))
        (let [end (+ local-total central-total)]
          (u32 end 0x06054b50) (u16 (+ end 4) 0) (u16 (+ end 6) 0)
          (u16 (+ end 8) (count parts)) (u16 (+ end 10) (count parts))
          (u32 (+ end 12) central-total) (u32 (+ end 16) local-total) (u16 (+ end 20) 0)
          out)))))

(defn blob
  "A promise of a zip Blob of `files`, [[file-name Blob] ...]."
  [files]
  (-> (js/Promise.all (clj->js (map (fn [[name ^js b]] (-> (.arrayBuffer b) (.then (fn [buf] #js [name (js/Uint8Array. buf)])))) files)))
      (.then (fn [pairs]
               (let [entries (map (fn [^js p] [(aget p 0) (aget p 1)]) (array-seq pairs))]
                 (js/Blob. #js [(build entries (js/Date.))] #js {:type "application/zip"}))))))
