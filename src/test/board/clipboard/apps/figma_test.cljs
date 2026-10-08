(ns board.clipboard.apps.figma-test
  (:require ["fs" :as fs]
            [board.clipboard.apps.figma.geometry :as geometry]
            [board.clipboard.apps.figma.kiwi :as kiwi]
            [board.clipboard.apps.build :as build]
            [board.clipboard.apps.figma.model :as model]
            [board.clipboard.apps.figma.prepare :as prepare]
            [board.clipboard.apps.figma.read :as read]
            [board.clipboard.apps.figma.text :as text]
            [board.table.model :as table]
            [cljs.test :refer [deftest is testing]]))

(defn- fixture-html [name]
  (.-html (js/JSON.parse (.readFileSync fs (str "parity/fixtures/" name ".clip.json") "utf8"))))

(defn- nodes-of [name] (get-in (read/read-clip {:html (fixture-html name)}) [:payload :nodeChanges]))

;; ---------------------------------------------------------------------------
;; Reading the paste

(deftest a-paste-of-figjam-is-read
  (let [{:keys [payload fingerprint]} (read/read-clip {:html (fixture-html "figma-basic")})]
    (is (string? fingerprint))
    (is (= ["STICKY" "SHAPE_WITH_TEXT" "TEXT" "CONNECTOR"] (map :type (:nodeChanges payload))))
    (is (= [[7 1] [7 2] [7 3] [7 4]] (map model/guid (mapcat :nodes (:clipboardSelectionRegions payload)))))
    (testing "the nodes are maps, their enums the names of the schema"
      (let [sticky (first (:nodeChanges payload))]
        (is (= "Buy milk" (get-in sticky [:textData :characters])))
        (is (= {:x 240 :y 240} (:size sticky)))
        (is (= "CENTER" (:textAlignHorizontal sticky)))))))

(deftest the-lines-of-connectors-come-with-them
  (let [by-type (group-by :type (nodes-of "figma-connectors"))
        curved (first (filter #(= "CURVED" (:connectorLineStyle %)) (get by-type "CONNECTOR")))]
    (is (= 3 (count (get-in curved [:figma/connector-geometry :points]))))
    (is (= {:x 0 :y 0} (select-keys (get-in curved [:figma/connector-geometry :start]) [:x :y])))
    (is (= {:x 200 :y 300} (get-in curved [:figma/connector-geometry :end])))))

(deftest what-is-not-figjam-is-not-read
  (is (nil? (read/read-clip {:html "<p>hello</p>"})))
  (is (nil? (read/read-clip {:text "hello"})))
  (testing "a paste of Figma design, not of FigJam"
    (is (nil? (read/read-clip {:html (.replace (fixture-html "figma-basic") (js/RegExp. "\\(figmeta\\)[A-Za-z0-9+/=]+")
                                                (str "(figmeta)" (js/btoa "{\"editorType\":\"design\"}")))})))))

(deftest a-paste-that-cannot-be-decoded-is-refused
  (let [html (fixture-html "figma-basic")
        broken (.replace html (js/RegExp. "\\(figma\\)([A-Za-z0-9+/]{40})") "(figma)AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")]
    (is (= {:error {:reason :unsupported-version}} (read/read-clip {:html broken})))
    (is (= {:error {:reason :invalid-envelope}}
           (read/read-clip {:html "<span data-buffer=\"<!--(figma)!!!(/figma)-->\"></span>"})))))

(deftest kiwi-numbers
  (let [r (fn [bytes] (let [f #'kiwi/varuint! rd (#'kiwi/reader (js/Uint8Array.from (clj->js bytes)))] (f rd)))]
    (is (= 0 (r [0])))
    (is (= 300 (r [172 2])))
    (is (= 4294967295 (r [255 255 255 255 15])))
    (is (thrown? js/Error (r [255 255 255 255 255 1])))))

;; ---------------------------------------------------------------------------
;; The connectors' lines

(defn- network-bytes [vertices edges]
  (let [buf (js/ArrayBuffer. (+ 12 (* 12 (count vertices)) (* 28 (count edges))))
        v (js/DataView. buf)]
    (.setUint32 v 0 (count vertices) true)
    (.setUint32 v 4 (count edges) true)
    (doseq [[i [style x y]] (map-indexed vector vertices)]
      (.setUint32 v (+ 12 (* 12 i)) style true)
      (.setFloat32 v (+ 16 (* 12 i)) x true)
      (.setFloat32 v (+ 20 (* 12 i)) y true))
    (doseq [[j [a b]] (map-indexed vector edges)]
      (let [at (+ 12 (* 12 (count vertices)) (* 28 j))]
        (.setUint32 v (+ at 4) a true)
        (.setUint32 v (+ at 16) b true)))
    (js/Uint8Array. buf)))

(defn- connector-with [blob start-cap end-cap]
  {:type "CONNECTOR" :connectorStartCap start-cap :connectorEndCap end-cap :connectorLineStyle "STRAIGHT"
   :derivedImmutableFrameData {:overrides [{:guidPath {:guids [{:sessionID 4e7 :localID 0}]}
                                            :transform {:m00 1 :m10 0 :m01 0 :m11 1 :m02 10 :m12 20}
                                            :vectorData {:vectorNetworkBlob 0
                                                         :styleOverrideTable [{:styleID 1 :strokeCap start-cap} {:styleID 2 :strokeCap end-cap}]}}]}
   })

(deftest a-connector-line-starts-and-ends-where-its-network-says
  (let [blob (network-bytes [[1 0 0] [2 100 50]] [[0 1]])
        n (connector-with blob "NONE" "ARROW_LINES")]
    (is (= {:start {:x 10 :y 20} :end {:x 110 :y 70} :points []}
           (geometry/connector-geometry n #js [#js {:bytes blob}])))
    (testing "a line of another number of ends is not one"
      (is (nil? (geometry/connector-geometry (assoc n :connectorStartCap "ROUND") #js [#js {:bytes blob}])))
      (is (nil? (geometry/connector-geometry n #js [#js {:bytes (js/Uint8Array. 4)}]))))))

;; ---------------------------------------------------------------------------
;; The nodes in order

(defn- n
  ([id type] (n id type nil))
  ([id type parent & {:as more}]
   (merge {:guid {:sessionID 1 :localID id} :type type :size {:x 100 :y 50}
           :transform {:m00 1 :m10 0 :m01 0 :m11 1 :m02 (* 10 id) :m12 0}
           :parentIndex {:guid {:sessionID 1 :localID (or parent 0)} :position (str (char (+ 33 id)))}}
          more)))

(def ^:private canvas {:guid {:sessionID 1 :localID 0} :type "CANVAS"})

(defn- payload [nodes roots]
  {:nodeChanges (into [canvas] nodes) :clipboardSelectionRegions [{:nodes (mapv (fn [i] {:sessionID 1 :localID i}) roots)}]})

(deftest nodes-are-placed-by-their-ancestors
  (let [{:keys [nodes]} (model/normalize (payload [(n 1 "SECTION" 0 :size {:x 400 :y 300})
                                                   (n 2 "STICKY" 1)] [1]))]
    (is (= [[1 1] [1 2]] (map :id nodes)))
    (is (= [nil [1 1]] (map :parent nodes)))
    (is (= {:x 30 :y 0 :width 100 :height 50} (:rect (second nodes))))
    (is (= 0 (:angle (second nodes))))))

(deftest a-turned-node-has-its-angle
  (let [{[node] :nodes} (model/normalize (payload [(n 1 "STICKY" 0 :transform {:m00 0 :m10 1 :m01 -1 :m11 0 :m02 100 :m12 0})] [1]))]
    (is (< (js/Math.abs (- 90 (:angle node))) 1e-9))
    (is (= {:width 100 :height 50} (select-keys (:rect node) [:width :height])))))

(deftest hidden-and-empty-nodes-make-nothing
  (let [{:keys [nodes]} (model/normalize (payload [(n 1 "STICKY" 0 :visible false)
                                                   (n 2 "FRAME" 0)
                                                   (n 3 "STICKY" 2 :phase "REMOVED")
                                                   (n 4 "STICKY" 0 :size {:x 0 :y 50})
                                                   (n 5 "CONNECTOR" 0 :size {:x 0 :y 0})
                                                   (n 6 "STICKY" 2)] [1 2 4 5]))]
    (is (= [[1 2] [1 6] [1 5]] (map :id nodes)))
    (testing "what lies in a frame is in it"
      (is (= [nil [1 2] nil] (map :parent nodes))))))

(deftest children-are-in-the-order-of-their-positions
  (let [{:keys [nodes]} (model/normalize (payload [(n 1 "GROUP") (n 3 "STICKY" 1) (n 2 "STICKY" 1)] [1]))]
    (is (= [[1 1] [1 2] [1 3]] (map :id nodes)))))

(deftest a-selected-node-in-a-selected-node-is-made-once
  (is (= [[1 1] [1 2]] (map :id (:nodes (model/normalize (payload [(n 1 "GROUP") (n 2 "STICKY" 1)] [1 2])))))))

(deftest a-payload-that-is-not-consistent-is-refused
  (let [reason (fn [p] (try (model/normalize p) nil (catch :default e (:reason (kiwi/error-of e)))))]
    (is (= :invalid-objects (reason (payload [(n 1 "STICKY" 0) (n 1 "STICKY" 0)] [1]))))
    (is (= :invalid-objects (reason (payload [(n 1 "STICKY" 0)] [7]))))
    (is (= :invalid-hierarchy (reason (payload [(n 1 "GROUP" 2) (n 2 "GROUP" 1) (n 3 "STICKY" 1)] [3]))))))

;; ---------------------------------------------------------------------------
;; Text

(defn- blocks [t] (mapv (juxt :tag :indent #(mapv (juxt :text :marks) (:leaves %))) (:blocks t)))

(def ^:private styles
  [{:styleID 1 :fontName {:style "Bold"}} {:styleID 2 :fontName {:style "Semibold Italic"}}
   {:styleID 3 :textDecoration "STRIKETHROUGH"} {:styleID 4 :hyperlink {:url "https://example.com"}}
   {:styleID 5 :hyperlink {:url "javascript:alert(1)"}} {:styleID 6 :fontSize 40}])

(defn- text-node [chars ids & {:as more}]
  (merge {:type "TEXT" :fontSize 20 :textData {:characters chars :characterStyleIDs ids :styleOverrideTable styles}} more))

(deftest text-keeps-its-styles
  (is (= [[:p 0 [["a" []] ["b" [:b]] ["c" [:i :b]] ["d" [:s]] ["e" [[:a {:href "https://example.com"}]]] ["f" []]]]]
         (blocks (text/read-text (text-node "abcdef" [0 1 2 3 4 5]) true))))
  (testing "a link that is not http is not a link"
    (is (= [[:p 0 [["x" []]]]] (blocks (text/read-text (text-node "x" [5]) true))))))

(deftest text-is-a-block-a-line
  (let [t (text/read-text (text-node "Head\nitem\nsub\nafter" [0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0]
                                     :textData {:characters "Head\nitem\nsub\nafter" :characterStyleIDs []
                                                :lines [{:lineType "HEADER"} {:lineType "UNORDERED_LIST" :indentationLevel 1}
                                                        {:lineType "ORDERED_LIST" :indentationLevel 3} {:lineType "PLAIN"}]})
                          true)]
    (is (= [[:h1 0 [["Head" []]]] [:ul 0 [["item" []]]] [:ol 2 [["sub" []]]] [:p 0 [["after" []]]]] (blocks t)))))

(deftest soft-returns-break-the-line-where-the-text-has-none
  (let [chars (str "a" (js/String.fromCharCode 8232) "b")]
    (is (= [[:p 0 [["a" []] ["" [:soft-return]] ["b" []]]]] (blocks (text/read-text (text-node chars [0 0 0]) true))))
    (is (= [[:p 0 [["a" []]]] [:p 0 [["b" []]]]]
           (blocks (text/read-text (text-node chars [0 0 0] :textData {:characters chars :characterStyleIDs []
                                                                          :lines [{} {}]})
                                   false))))))

(deftest the-size-is-the-one-of-most-of-the-text
  (is (= 40 (:font-size (text/read-text (text-node "abcdef" [6 6 6 0 0 6]) true))))
  (is (= 20 (:font-size (text/read-text (text-node "abcdef" [6 0 0 0 0 6]) true))))
  (is (= 20 (:font-size (text/read-text (text-node "" []) true)))))

(deftest text-is-aligned-as-the-node-says
  (is (= [:right :top] ((juxt :align :vertical-align) (text/read-text (text-node "x" [0] :textAlignHorizontal "RIGHT") true))))
  (is (= [:center :bottom] ((juxt :align :vertical-align) (text/read-text (text-node "x" [0] :textAlignHorizontal "CENTER" :textAlignVertical "BOTTOM") true))))
  (is (= :center (:vertical-align (text/read-text (text-node "x" [0] :type "SHAPE_WITH_TEXT" :textAlignVertical "BOTTOM") true)))))

(deftest the-text-of-a-shape-may-be-in-its-generated-data
  (let [shape {:type "SHAPE_WITH_TEXT"
               :nodeGenerationData {:overrides [{:guidPath {:guids [{:sessionID 4e7 :localID 1}]}
                                                 :textData {:characters "inside" :characterStyleIDs [] :styleOverrideTable []}}
                                                {:guidPath {:guids [{:sessionID 4e7 :localID 0}]} :fillPaints [{:type "SOLID"}]}]}}]
    (is (= [[:p 0 [["inside" []]]]] (blocks (text/read-text shape true))))
    (is (= [{:type "SOLID"}] (:fillPaints (text/body shape))))
    (is (nil? (text/read-text {:type "SHAPE_WITH_TEXT"} true)))))

;; ---------------------------------------------------------------------------
;; Drawings, tables, code, components and mind maps

(deftest a-pen-drawing-comes-with-the-line-it-draws
  (let [nodes (nodes-of "figma-drawings")
        segments (mapv #(get-in % [:figma/freehand-geometry :segments]) nodes)]
    (testing "the first six are lines a pen draws, the others a dash, a fill, a loop, a flat cap and two strokes"
      (is (= [true true true true true true false false false false false] (mapv some? segments))))
    (testing "the points come in the order of the line, the handles with them"
      (is (= [{:x 0 :y 80} {:x 100 :y 0} {:x 200 :y 80}] (mapv :point (first segments))))
      (is (= {:x 20 :y 0} (:handle-out (first (first segments)))))
      (is (= {:x -30 :y 0} (:handle-in (second (first segments))))))
    (testing "a network is scaled to the size of its node"
      (is (= [{:x 0 :y 0} {:x 200 :y 100} {:x 100 :y 100}] (mapv :point (nth segments 3)))))
    (testing "vertices in another order than the line goes"
      (is (= [{:x 0 :y 0} {:x 50 :y 50} {:x 100 :y 100}] (mapv :point (nth segments 5)))))))

(deftest columns-are-as-wide-as-the-table-says-and-no-narrower-than-45
  (let [near (fn [a b] (every? #(< (js/Math.abs %) 1e-6) (map - a b)))]
    (is (near [156.23529411764704 78.11764705882352 97.64705882352942] (table/fitted-widths 340 [160 80 100])))
    (is (near [45 379] (table/fitted-widths 430 [30 400])))
    (is (near [100 100] (table/fitted-widths 206 [0 0])))))

(deftest a-code-block-is-in-the-syntax-its-language-names
  (is (= :plain (build/code-syntax "PLAINTEXT")))
  (is (= :javascript (build/code-syntax "JAVASCRIPT")))
  (is (= :csharp (build/code-syntax "CSHARP")))
  (is (= :auto (build/code-syntax "NOPE")))
  (is (= :auto (build/code-syntax nil))))

(deftest the-icon-of-a-cloud-provider-is-named-by-its-symbol
  (is (= "amazon-simple-storage-service" (prepare/vendor-icon-name "AWS" "Service=Amazon S3" "Arch_Amazon-Simple-Storage-Service_64")))
  (is (= "aws-lambda-function" (prepare/vendor-icon-name "AWS" "Type=Lambda Function" "Other")))
  (is (= "amazon-efs" (prepare/vendor-icon-name "AWS" "Service=Elastic File System" "x/Arch_Amazon-Elastic-File-System_16")))
  (is (= "azure-virtual-machine-classic" (prepare/vendor-icon-name "Azure" "Name=Virtual Machine (Classic)" "x")))
  (is (= "gcp-cloud-run" (prepare/vendor-icon-name "Google" "Product=Cloud Run" "x")))
  (is (nil? (prepare/vendor-icon-name "Google" "NoVariant" "x"))))

(deftest the-text-of-a-tree-is-a-mind-map
  (let [entry (fn [id parent-id x & {:as more}]
                {:id [7 id] :parent nil :rect {:x x :y 0 :width 100 :height 40}
                 :source (merge {:type "TEXT" :diagramLayoutRuleType "TREE"
                                 :diagramParentIndex (when parent-id {:guid {:sessionID 7 :localID parent-id} :position "!"})}
                                more)})
        entries (prepare/mind-maps [(entry 1 nil 400) (entry 2 1 700) (entry 3 1 100) (entry 4 2 1000)
                                    {:id [7 5] :rect {:x 0 :y 0 :width 1 :height 1} :source {:type "TEXT"}}])
        by-id (into {} (map (juxt :id :mindmap)) entries)]
    (is (= {:level 0 :anchor {:x 400 :y 0}} (get by-id [7 1])))
    (is (= [1 :right [7 1]] ((juxt :level :side :parent) (get by-id [7 2]))))
    (is (= [1 :left] ((juxt :level :side) (get by-id [7 3]))))
    (is (= [2 :right [7 2]] ((juxt :level :side :parent) (get by-id [7 4]))))
    (is (nil? (get by-id [7 5])))
    (testing "the parent of a node is the one above it in the tree"
      (is (= [[7 1] [7 2]] (map :parent (filter (comp #{[7 2] [7 4]} :id) entries)))))))
