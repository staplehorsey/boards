(ns editor.spelling.hunspell-test
  (:require [cljs.test :refer [deftest is]]
            [editor.spelling.hunspell :as hunspell]
            [editor.spelling.packs :as packs]))

(def ^:private fs (js/require "fs"))

(defn- read-file [url] (.readFileSync fs (str "public" url) "utf8"))

(def ^:private english
  (delay (let [{:keys [aff dic extra]} (get packs/packs "en")]
           (hunspell/make (read-file aff) (map read-file (cons dic extra))))))

(deftest words-in-the-dictionary-are-right
  (is (hunspell/supported? @english))
  (is (every? #(hunspell/spell? @english %) ["hello" "world" "this" "is" "a" "test" "parity"])))

(deftest affixes-make-words
  (is (every? #(hunspell/spell? @english %) ["walked" "dogs" "quickly" "unhappy" "rewrite" "running" "boxes" "children"])))

(deftest capitals-follow-hunspell
  ;; A lower case entry takes its capitalized and upper case forms.
  (is (every? #(hunspell/spell? @english %) ["Hello" "HELLO" "Parity"]))
  ;; A capitalized entry only its own (and upper case) forms.
  (is (hunspell/spell? @english "London"))
  (is (hunspell/spell? @english "LONDON"))
  (is (not (hunspell/spell? @english "london"))))

(deftest apostrophes-and-hyphens
  (is (hunspell/spell? @english "don't"))
  (is (hunspell/spell? @english "don’t"))
  (is (hunspell/spell? @english "it's"))
  (is (hunspell/spell? @english "well-known")))

(deftest misspellings-are-wrong
  (is (not-any? #(hunspell/spell? @english %) ["helo" "wrld" "tset" "mroe" "Helo" "recieve"])))
