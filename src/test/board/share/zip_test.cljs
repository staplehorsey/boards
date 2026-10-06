(ns board.share.zip-test
  (:require [board.share.zip :as zip]
            [cljs.test :refer [deftest is]]))

(defn- bytes-of [s] (.encode (js/TextEncoder.) s))

(deftest crc32-of-known-strings
  (is (= 0xCBF43926 (zip/crc32 (bytes-of "123456789"))))
  (is (= 0 (zip/crc32 (bytes-of "")))))

(deftest a-zip-lists-its-files
  (let [out (zip/build [["a.png" (bytes-of "hello")] ["b c (2).png" (bytes-of "world!")]] (js/Date. 2024 0 2 3 4 6))
        view (js/DataView. (.-buffer out))
        end (- (.-length out) 22)]
    (is (= 0x04034b50 (.getUint32 view 0 true)))
    (is (= 0x06054b50 (.getUint32 view end true)))
    (is (= 2 (.getUint16 view (+ end 10) true)))
    ;; The central directory starts where the end record says, and its first entry points at the first file.
    (let [central (.getUint32 view (+ end 16) true)]
      (is (= 0x02014b50 (.getUint32 view central true)))
      (is (= 0 (.getUint32 view (+ central 42) true)))
      (is (= (zip/crc32 (bytes-of "hello")) (.getUint32 view (+ central 16) true))))
    ;; The first file's bytes follow its name.
    (is (= "hello" (.decode (js/TextDecoder.) (.slice out 35 40))))))
