(ns editor.spelling.hunspell-test
  (:require [cljs.test :refer [async deftest is]]
            [editor.spelling.hunspell :as hunspell]
            [editor.spelling.packs :as packs]))

(def ^:private fs (js/require "fs"))

(defn- read-file [url] (js/Uint8Array. (.readFileSync fs (str "public" url))))

(deftest the-originals-hunspell-checks-words
  (async done
    (-> (hunspell/load-module!)
        (.then
         (fn [module]
           (let [{:keys [aff dic extra]} (get packs/packs "en")
                 d (hunspell/make module (read-file aff) (read-file dic) (map read-file extra))
                 right ["hello" "world" "parity" "walked" "dogs" "quickly" "unhappy" "children"
                        "Hello" "HELLO" "London" "LONDON" "don't" "it's" "well-known"]
                 wrong ["helo" "wrld" "tset" "mroe" "Helo" "recieve" "london"]]
             (is (every? #(hunspell/spell? d %) right))
             (is (not-any? #(hunspell/spell? d %) wrong))
             (is (some #{"hello"} (hunspell/suggest d "helo")))
             (done))))
        (.catch (fn [e] (is (nil? e)) (done))))))
