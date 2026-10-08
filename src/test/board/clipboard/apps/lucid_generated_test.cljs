(ns board.clipboard.apps.lucid-generated-test
  (:require [board.clipboard.apps.lucid.generated :as generated]
            [board.clipboard.apps.lucid.geometry :as geometry]
            [board.clipboard.apps.lucid.model :as model]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.widgets :as widgets]
            [cljs.test :refer [deftest is testing]]))

(defn- block [id class x y w h & {:as props}]
  {:id id :Action {:Action "CreateBlock" :Class class
                   :Properties (merge {:BoundingBox {:x x :y y :w w :h h} :ZOrder (js/parseInt id)} props)}})

(defn- generator [id class x y w h props data]
  {:id id :Action {:Action "NoOp"} :IsGenerator true
   :GeneratorData (merge {:p (merge {:ClassName class :BoundingBox {:x x :y y :w w :h h} :ZOrder (js/parseInt id)} props)} data)})

(defn- near? [a b] (< (js/Math.abs (- a b)) 1e-6))

(deftest reads-the-numbers-a-name-is-followed-by
  (is (= [1 2 10] (read/numbered {:Field1 1 :Field10 1 :Field2 1 :FieldX 1 :Other3 1} "Field"))))

(deftest a-pool-has-the-lanes-it-says
  (let [pool {:id "p" :kind :block :class "UMLMultiLanePoolBlock" :z 1 :rect {:x 0 :y 0 :width 300 :height 200}
              :props {:PrimaryLane [100 200] :PrimaryLaneTitleHeight 25 :PrimaryLaneTextAreaIds ["a" "b"] :a {:t "A" :m []}}}
        [first-lane second-lane :as lanes] (generated/lanes pool)]
    (is (= ["p/lane-0" "p/lane-1"] (map :id lanes)))
    (is (= [:lane :lane] (map :kind lanes)))
    (is (= "p" (:owner first-lane)))
    (is (= {:t "A" :m []} (get-in first-lane [:props :Text])))
    (testing "side by side, under the title band (25 of Lucid's units are 20 of the board's)"
      (is (near? 20 (get-in first-lane [:rect :y])))
      (is (near? 180 (get-in first-lane [:rect :height])))
      (is (near? 100 (get-in first-lane [:rect :width])))
      (is (near? 100 (get-in second-lane [:rect :x])))
      (is (near? 200 (get-in second-lane [:rect :width]))))))

(deftest a-pool-with-no-lanes-says-none
  (is (nil? (generated/lanes {:id "p" :rect {:x 0 :y 0 :width 10 :height 10} :props {}})))
  (is (nil? (generated/lanes {:id "p" :rect {:x 0 :y 0 :width 10 :height 10} :props {:PrimaryLane [0 5]}}))))

(deftest a-generator-carries-the-blocks-it-makes
  (let [o (generator "g" "Whatever" 0 0 10 10 {:ZOrder 4}
                     {:acs [{:Action "CreateBlock" :Class "ProcessBlock" :Properties {:ZOrder 2}}
                            {:Action "CreateLine" :Properties {:ZOrder 1}}
                            {:Action "CreateBlock" :id "mine" :Class "ProcessBlock" :Properties {}}
                            {:Action "Other" :Properties {}}]})
        made (generated/actions o)]
    (is (= ["mine" "g/line-1" "g/block-0"] (map :id made)) "in the order of their z, the ones without a name given one")
    (is (= [4.25 4.5 4.75] (map #(get-in % [:Action :Properties :ZOrder]) made)) "between the generator's z and the next")))

(deftest a-timeline-makes-a-section-and-its-dates
  (let [n {:id "t" :kind :generator :class "TimelineGenerator" :z 3 :rect {:x 100 :y 50 :width 400 :height 100}
           :props {:TimelineStart "2024-01-01" :TimelineEnd "2024-01-03" :TimelineUnits "days"}}
        [section dates] (generated/generated n)]
    (is (= ["t/timeline" "t/dates"] [(:id section) (:id dates)]))
    (is (= [:section :dates] [(:kind section) (:kind dates)]))
    (is (= "t/timeline" (:owner dates)))
    (is (near? 1.6 (- (:y (:rect dates)) (:y (:rect n)))) "a little under the top, where the section's margin ends")
    (is (= :days (keyword (:TimelineUnits (:props dates)))))))

(deftest a-mind-map-has-a-topic-for-each-item
  (let [items {:a {:Id "root" :Text "Root" :ParentId nil} :b {:Id "x" :Text "X" :ParentId "root"} :c {:Id "y" :Text "Y" :ParentId "x"}}
        n {:id "m" :kind :generator :class "IntelligentMindMapGenerator" :z 2
           :props {:Location {:x 100 :y 100} (keyword "TreeLoc-\"x\"") 1}
           :generator {:cs [{:id "items" :s {:Fields [{:Name "Id"} {:Name "Text"} {:Name "ParentId"}]} :is items}]}}
        topics (generated/generated n)
        by-text (into {} (map (juxt #(get-in % [:props :Text]) identity)) topics)]
    (is (= 3 (count topics)))
    (is (= [0 1 2] (map #(:level (by-text %)) ["Root" "X" "Y"])))
    (is (= [nil :left :left] (map #(:side (by-text %)) ["Root" "X" "Y"])) "a branch goes the side it says, its leaves with it")
    (is (= "m" (:owner (by-text "Root"))))
    (is (= (:id (by-text "Root")) (:owner (by-text "X"))))
    (is (= {:x 0 :y 60 :width 160 :height 40} (:rect (by-text "Root"))) "all at the generator's location, which the layout spreads")))

(deftest an-org-chart-has-its-people-in-trees
  (let [person (fn [k boss] {:t "tree" :k k :f {(keyword "018__Name__") k} :ie (if boss [{:nf boss}] [])})
        n {:id "o" :kind :generator :class "OrgChart2018" :z 1 :rect {:x 0 :y 0 :width 900 :height 500}
           :props {}
           :generator {:gs {:Items {:n [(person "ceo" nil) (person "a" "ceo") (person "b" "ceo")]}}}}
        nodes (generated/generated n)
        cards (filter #(= :card (:kind %)) nodes)
        lines (filter #(= :line (:kind %)) nodes)
        at (into {} (map (juxt :id :rect)) cards)]
    (is (= 3 (count cards)))
    (is (= 2 (count lines)))
    (is (= {:Block "o/person-ceo" :LinkX 0.5 :LinkY 1 :Style "None"} (get-in (first lines) [:props :Endpoint1])))
    (testing "the boss is above and over the middle of the two who report to it"
      (let [ceo (at "o/person-ceo") a (at "o/person-a") b (at "o/person-b")]
        (is (< (:y ceo) (:y a)))
        (is (= (:y a) (:y b)))
        (is (near? (+ (:x ceo) (/ (:width ceo) 2)) (/ (+ (:x a) (/ (:width a) 2) (:x b) (/ (:width b) 2)) 2)))))))

(deftest a-matrix-without-blocks-is-its-rows-and-columns
  (let [item (fn [k v prop] {:keyvalue k :value v :groupingproperty {:dict {:value prop}}})
        n {:id "x" :kind :generator :class "DynamicMatrixGenerator" :z 1 :rect {:x 0 :y 0 :width 400 :height 300} :props {}
           :generator {:cs [{:id "i" :is {:a (item "k1" "Rowy" "Team") :b (item "k2" "Coly" "Phase")}}]
                       :grapht [{:p {:Type "RowsGraph" :GroupByProperties [{:value "Team"} {:value "Phase"}]}}]}}
        [matrix :as nodes] (generated/generated n)]
    (is (= 1 (count nodes)))
    (is (= :matrix (:kind matrix)))
    (is (= ["Rowy"] (:rows matrix)))
    (is (= ["Coly"] (:columns matrix)))))

(deftest a-chart-brings-the-nodes-its-generators-make
  (let [{:keys [nodes]} (model/normalize
                         {:Objects [(generator "1" "TimelineGenerator" 0 0 400 100
                                               {:TimelineStart "2024-01-01" :TimelineEnd "2024-01-02" :TimelineUnits "days"} {})
                                    (block "2" "ProcessBlock" 20 20 40 20)]})]
    (is (= #{"1" "1/timeline" "1/dates" "2"} (set (map :id nodes))))
    (is (= ["1/timeline"] (keep #(when (= "2" (:id %)) (:parent %)) nodes)) "what lies in the section is held by it")))

(deftest the-devices-of-a-mockup-say-the-scale
  (let [phone (fn [w h] {:class "iOSDeviceiPhone6s" :angle 0 :props {:BoundingBox {:x 0 :y 0 :w w :h h}}})]
    (is (= 0.8 (widgets/device-scale [])))
    (is (= 0.8 (widgets/device-scale [{:class "RectangleBlock" :angle 0 :props {}}])))
    (testing "a phone drawn at the size its frame has makes the scale of its frame's screen to its own"
      (is (near? (/ 376 375) (widgets/device-scale [(phone 437 881)]))))
    (testing "what it makes can't be far from the usual"
      (is (= 0.8 (widgets/device-scale [(phone 4370 8810)]))))))

(deftest reads-the-widgets-of-interface-blocks
  (binding [geometry/*scale* 0.8]
    (is (= {:widget :button :label "Save"} (widgets/widget "UI2ButtonBlock" {:Text {:t "Save" :m []}})))
    (is (= {:widget :input :text "Find" :icon :search} (widgets/widget "UI2SearchBlock" {:Search {:t "Find" :m []}})))
    (is (= {:widget :slider :axis :vertical :value 0.5} (widgets/widget "UI2VSliderBlock" {:ScrollVal 0.5})))
    (is (= {:widget :progress :value 1} (widgets/widget "UI2ProgressBarBlock" {:ScrollVal 7})) "a position stays between 0 and 1")
    (is (= {:widget :tabs :axis :horizontal :panel? true :selected 1 :labels ["A" "B"]}
           (widgets/widget "UI2TabBarContainerBlock" {:Tabs 2 :Tab_1 {:t "A" :m []} :Tab_2 {:t "B" :m []} :Selected 2})))
    (is (= [{:label "x" :checked? true} {:label "y" :checked? false}]
           (:options (widgets/widget "UI2RadioBlock" {:Options 2 :Option_1 {:t "x" :m []} :Option_2 {:t "y" :m []} :Selected 1}))))
    (is (= [{:label "Open"} {:separator? true} {:label "Copy" :shortcut "Ctrl+C" :checked? true}]
           (:items (widgets/widget "UI2ContextMenuBlock" {:Data "Open\n=\nx Copy,Ctrl+C"}))))
    (is (= [{:label "docs" :depth 0 :open? true :folder? true} {:label "a" :depth 2 :open? false :folder? false}]
           (:items (widgets/widget "UI2TreePaneBlock" {:Data "v docs\n_ a"}))))
    (is (= [["a" "☑ b"]] (:rows (widgets/widget "UI2TableBlock" {:Cell_0_0 {:t "a" :m []} :Cell_0_1 {:t "[x] b" :m []}}))))
    (is (nil? (widgets/widget "RectangleBlock" {})))))
