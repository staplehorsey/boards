(ns board.mermaid.parse-test
  (:require [board.mermaid.parse :as parse]
            [cljs.test :refer [deftest is]]))

(deftest a-simple-flowchart
  (let [g (parse/parse "flowchart TD\n  A[Start] --> B{Decide}\n  B -->|yes| C(Done)\n  B -->|no| A")]
    (is (= :td (:direction g)))
    (is (= ["A" "B" "C"] (:order g)))
    (is (= {:id "A" :text "Start" :shape-type :rect} (get-in g [:nodes "A"])))
    (is (= :diamond (get-in g [:nodes "B" :shape-type])))
    (is (= [{:from "A" :to "B" :to-end :arrow}
            {:from "B" :to "C" :to-end :arrow :text "yes"}
            {:from "B" :to "A" :to-end :arrow :text "no"}]
           (:edges g)))))

(deftest shapes-and-links
  (let [g (parse/parse "graph LR\n  A((circle)) -.-> B[(db)]\n  B ==> C{{hex}}\n  C --- D([pill])\n  D --o E[/para/]\n  E <--> F")]
    (is (= :lr (:direction g)))
    (is (= [:ellipse :cylinder :hexagon :pill :parallelogram nil]
           (map #(get-in g [:nodes % :shape-type]) ["A" "B" "C" "D" "E" "F"])))
    (is (= 90 (get-in g [:nodes "C" :angle])))
    (is (= [:dashes :fill nil nil nil]
           (map :line-style (take 5 (:edges g)))))
    (is (= [:arrow :arrow nil :circle]
           (map :to-end (take 4 (:edges g)))) "--- has no end of its own")
    (is (= {:from "E" :to "F" :from-end :arrow :to-end :arrow} (last (:edges g))))))

(deftest text-in-the-link
  (let [g (parse/parse "graph TD\n A -- says hi --> B\n B -. maybe .-> C\n C == sure ==> D")]
    (is (= ["says hi" "maybe" "sure"] (map :text (:edges g))))
    (is (= [nil :dashes :fill] (map :line-style (:edges g))))))

(deftest groups-and-chains
  (let [g (parse/parse "flowchart LR\n A & B --> C & D --> E")]
    (is (= 5 (count (:order g))))
    (is (= #{["A" "C"] ["A" "D"] ["B" "C"] ["B" "D"] ["C" "E"] ["D" "E"]}
           (set (map (juxt :from :to) (:edges g)))))))

(deftest styles-and-classes
  (let [g (parse/parse "graph TD\n A:::hot --> B\n classDef hot fill:#f96,stroke:#333\n style B fill:#9f6\n linkStyle 0 stroke:#f00")]
    (is (= ["hot"] (get-in g [:nodes "A" :classes])))
    (is (= {:fill "#f96" :stroke "#333"} (get-in g [:class-defs "hot"])))
    (is (= [[["B"] {:fill "#9f6"}]] (:node-styles g)))
    (is (= [[["0"] {:stroke "#f00"}]] (:link-styles g)))))

(deftest subgraphs
  (let [g (parse/parse "flowchart TD\n  subgraph one [First group]\n    A --> B\n  end\n  B --> C")]
    (is (= {:id "one" :text "First group"} (get-in g [:subgraphs "one"])))
    (is (= ["one" "one" nil] (map #(get-in g [:nodes % :subgraph]) ["A" "B" "C"])))))

(deftest things-that-are-not-flowcharts
  (is (nil? (parse/parse "hello")))
  (is (nil? (parse/parse "graph TD\n")))
  (is (nil? (parse/parse nil)))
  (is (= ["A" "B"] (:order (parse/parse "```mermaid\ngraph TD\n%% a comment\nA --> B\nthis is nonsense !!\n```")))))
