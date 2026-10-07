(ns board.clipboard.data-test
  (:require [board.clipboard.data :as data]
            [cljs.test :refer [deftest is]]))

(deftest only-whole-web-addresses-are-links
  (is (data/url? "https://example.com/a?b=c"))
  (is (data/url? "http://example.com"))
  (is (not (data/url? "see https://example.com")))
  (is (not (data/url? "ftp://example.com/file")))
  (is (not (data/url? "just words"))))

(deftest plain-text-lines-keep-their-lists-and-indentation
  (is (= [[:p 0 "Shopping"] [:ul 1 "milk"] [:ol 1 "eggs"] [:p 0 "Done"]]
         (map (fn [{:keys [tag indent leaves]}] [tag (or indent 0) (:text (first leaves))])
              (data/plain-blocks "Shopping\n  - milk\n\n  1. eggs\nDone"))))
  (is (= [1] (map #(or (:indent %) 0) (data/plain-blocks "\t- deep"))))
  (is (= [2] (map #(or (:indent %) 0) (data/plain-blocks "\t\t- deeper"))))
  (is (nil? (data/plain-blocks "  \n\n"))))

(deftest text-reads-as-markdown-or-as-lines
  (is (true? (data/markdown? "# Title\n\nsome text")))
  (is (true? (data/markdown? "- one\n- two")))
  (is (false? (data/markdown? "just a plain line")))
  (is (= [:ul :ul] (map :tag (data/text-blocks "- one\n- two"))))
  (is (= [:p :p] (map :tag (data/text-blocks "one\ntwo")))))

(deftest tabs-make-a-table-when-the-rows-agree
  (let [t (data/text-table "Name\tRole\nAda\tEngineer")]
    (is (= 2 (count (:rows t))))
    (is (= ["Name" "Role"] (map #(-> % :blocks first :leaves first :text) (first (:rows t))))))
  (is (some? (data/text-table "a\tb\tc")))
  (is (nil? (data/text-table "a\tb\nc")))
  (is (nil? (data/text-table "no tabs here")))
  ;; Quoted cells hold tabs and new lines.
  (is (= "x\ty" (-> (data/text-table "\"x\ty\"\tz") :rows first first :blocks first :leaves first :text))))

(deftest loose-tables-take-any-text
  (is (= [[1] [1]] (map #(map (constantly 1) %) (:rows (data/loose-table "a\nb")))))
  (is (= 3 (count (first (:rows (data/loose-table "a\tb\tc\nd")))))))

(deftest lines-keep-blank-lines-as-empty-paragraphs
  (is (= [[:p "a"] [:p nil] [:p "b"]]
         (map (fn [{:keys [tag leaves]}] [tag (:text (first leaves))]) (data/lines-blocks "a\n\nb")))))
