(ns editor.core.model.nodes-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.model.nodes :as nodes]))

(defn- type-runs
  "Types each [text marks] at the end, as the editor does."
  [runs]
  (reduce (fn [c [s marks]] (nodes/insert-text c (count (nodes/text c)) s marks)) [] runs))

(deftest typing-with-marks-builds-the-references-tree
  ;; The reference saves this for Plain, defmod-b bold, defmod-i bi,
  ;; defmod-b it, defmod-i  after.
  (is (= ["Plain " [:b "bold" [:i "bi"]] [:i "it"] " after"]
         (type-runs [["Plain " []] ["bold" [:b]] ["bi" [:b :i]] ["it" [:i]] [" after" []]])))
  (is (= ["a " [:s "strike"] [:code "code"] [:highlight "hi"] " z"]
         (type-runs [["a " []] ["strike" [:s]] ["code" [:code]] ["hi" [:highlight]] [" z" []]]))))

(deftest soft-returns-stay-elements
  (let [c (type-runs [["abc" []] ["\n" []] ["next" []]])]
    (is (= ["abc" [:soft-return] "next"] c))
    (is (= "abc\nnext" (nodes/text c)))
    (is (= [nil nil 1 nil] (map (comp first :ids) (cons nil (nodes/leaves-with-ids c)))))))

(deftest marks-at-takes-the-run-before
  (let [c ["Plain " [:b "bold"] " after"]]
    (is (= [] (nodes/marks-at c 6)))
    (is (= [:b] (nodes/marks-at c 7)))
    (is (= [:b] (nodes/marks-at c 10)))
    (is (= [] (nodes/marks-at c 11)))))

(deftest marking-and-unmarking-a-range
  (let [c ["Plain bold after"]
        marked (nodes/set-mark c 6 10 :b true)]
    (is (= ["Plain " [:b "bold"] " after"] marked))
    (is (nodes/wrapped? marked 6 10 :b))
    (is (not (nodes/wrapped? marked 5 10 :b)))
    (is (= c (nodes/set-mark marked 0 16 :b false)))
    (is (= ["Plain " [:b "bo"] "ld after"] (nodes/set-mark marked 8 10 :b false)))))

(deftest deleting-keeps-marks
  (is (= ["Pl" [:b "old"] " after"] (nodes/delete-range ["Plain " [:b "bold"] " after"] 2 7)))
  (is (= ["Plain after"] (nodes/delete-range ["Plain " [:b "bold"] " after"] 6 11))))

(deftest marks-open-where-the-selection-starts
  ;; The reference saves [:s [:b …]] for defmod-b then defmod-shift-x on a word.
  (is (= ["Some words " [:s [:b "here"]]] (nodes/set-mark ["Some words " [:b "here"]] 11 15 :s true)))
  (is (= ["x" [:i "a" [:s "b"] "c"]] (nodes/set-mark ["x" [:i "abc"]] 2 3 :s true))))

(deftest links-end-where-they-end
  (let [c ["see " [:a {:href "x"} "docs"]]]
    (is (= [] (nodes/marks-at c 8)))
    (is (= [[:a {:href "x"}]] (nodes/marks-at c 6)))))
