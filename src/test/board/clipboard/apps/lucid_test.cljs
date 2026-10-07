(ns board.clipboard.apps.lucid-test
  (:require [board.clipboard.apps.lucid.model :as model]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.text :as text]
            [cljs.test :refer [deftest is]]
            [goog.string :as gstring]))

(defn- html-of [content]
  (str "<meta charset=\"utf-8\"><span data-lucid-type=\"application/vnd.lucid.chart.objects\" data-lucid-content=\""
       (gstring/htmlEscape content) "\">text</span>"))

(defn- rejection [f]
  (try (f) nil (catch :default e (read/error-of e))))

(defn- block [id class x y w h & {:as props}]
  {:id id :Action {:Action "CreateBlock" :Class class
                   :Properties (merge {:BoundingBox {:x x :y y :w w :h h}} props)}})

;; ---------------------------------------------------------------------------
;; Reading

(deftest reads-the-objects-a-clipboard-carries
  (is (= {:content "{\"Objects\":[]}"} (read/read-clip {:html (html-of "{\"Objects\":[]}")}))))

(deftest ignores-html-that-is-not-lucids
  (is (nil? (read/read-clip {:html "<p>text</p>"})))
  (is (nil? (read/read-clip {:html nil})))
  (is (nil? (read/read-clip {:html "<span data-lucid-type=\"something/else\" data-lucid-content=\"{}\"></span>"}))))

(deftest a-lucid-clipboard-without-json-is-an-error
  (is (= {:error {:reason :invalid-envelope}} (read/read-clip {:html (html-of "not json")})))
  (is (= {:error {:reason :invalid-envelope}}
         (read/read-clip {:html "<span data-lucid-type=\"application/vnd.lucid.chart.objects\"></span>"}))))

(deftest parses-with-keywords-and-refuses-the-too-deep
  (is (= {:Objects [{:id "1"}]} (read/parse "{\"Objects\":[{\"id\":\"1\"}]}")))
  (is (= {:reason :invalid-data} (rejection #(read/parse "{nope"))))
  (is (= {:reason :too-deep :limit 64}
         (rejection #(read/parse (str (apply str (repeat 70 "[")) (apply str (repeat 70 "]"))))))))

;; ---------------------------------------------------------------------------
;; The chart

(deftest blocks-are-in-board-units-and-in-order
  (let [{:keys [nodes]} (model/normalize {:Objects [(block "b" "RectangleBlock" 100 50 200 100 :ZOrder 2)
                                                     (block "a" "RectangleBlock" 0 0 10 10 :ZOrder 1 :Rotation js/Math.PI)]})]
    (is (= ["a" "b"] (map :id nodes)))
    (is (= {:x 80 :y 40 :width 160 :height 80} (:rect (second nodes))))
    (is (< (js/Math.abs (- 180 (:angle (first nodes)))) 1e-9))))

(deftest a-group-holds-its-members
  (let [{:keys [nodes by-id]} (model/normalize {:Objects [(block "a" "RectangleBlock" 0 0 10 10 :ZOrder 1)
                                                           (block "b" "RectangleBlock" 20 0 10 10 :ZOrder 2)
                                                           {:id "g" :Action {:Action "CrGr" :Properties {:Members {:a true :b true} :ZOrder 3}}}]})]
    (is (= ["g" "a" "b"] (map :id nodes)))
    (is (= "g" (:parent (by-id "a"))))
    (is (nil? (:parent (by-id "g"))))))

(deftest a-container-holds-what-lies-in-it
  (let [{:keys [by-id]} (model/normalize {:Objects [(block "c" "RectangleContainerBlock" 0 0 400 300 :Magnetize true :ZOrder 1)
                                                     (block "in" "RectangleBlock" 50 50 20 20 :ZOrder 2)
                                                     (block "out" "RectangleBlock" 500 50 20 20 :ZOrder 3)]})]
    (is (= "c" (:parent (by-id "in"))))
    (is (nil? (:parent (by-id "out"))))))

(deftest refuses-what-is-not-a-chart
  (is (= {:reason :invalid-objects} (rejection #(model/normalize {:Elements {}}))))
  (is (= {:reason :invalid-objects}
         (rejection #(model/normalize {:Objects [(block "a" "RectangleBlock" 0 0 1 1) (block "a" "RectangleBlock" 0 0 1 1)]}))))
  (is (= {:reason :invalid-hierarchy}
         (rejection #(model/normalize {:Objects [{:id "g" :Action {:Action "CrGr" :Properties {:Members {:g true}}}}]})))))

(deftest braces-bring-their-parts
  (let [{:keys [nodes]} (model/normalize {:Objects [(block "b" "BracketBlock" 0 0 40 200 :FloatingTitle {:t "Why"})]})]
    (is (= #{"b" "b/brace-0" "b/brace-1" "b/title"} (set (map :id nodes))))))

;; ---------------------------------------------------------------------------
;; Text

(deftest areas-are-put-together
  (is (nil? (text/text-area {:BoundingBox {}})))
  (is (= {:t "Hello" :m []} (text/text-area {:Text {:t "Hello" :m []}})))
  (is (= {:t "Head\nBody" :m [{:s 0 :e 4 :n "b" :v true}]}
         (text/text-area {:FieldNames ["Title" "Body"] :t_Title {:t "Head"} :t_Body {:t "Body"}}))))

(deftest text-is-a-block-a-line-with-its-marks
  (let [{:keys [blocks font-size align]} (text/read-area {:t "bold plain\nitem"
                                                          :m [{:s 0 :e 4 :n "b" :v true}
                                                              {:s 11 :e 15 :n "t" :v "ul"}
                                                              {:s 0 :e 15 :n "a" :v "center"}]}
                                                         true)]
    (is (= [:p :ul] (map :tag blocks)))
    (is (= [[:b] []] (map #(:marks (first (:leaves %))) blocks)))
    (is (= "bold" (:text (first (:leaves (first blocks))))))
    (is (= 22.22222222222222 font-size))
    (is (= :center align))))

(deftest the-size-most-of-the-text-has-is-the-text-size
  (is (= 40 (:font-size (text/read-area {:t "abcdef" :m [{:s 0 :e 5 :n "s" :v 40} {:s 5 :e 6 :n "s" :v 10}]} true)))))

(deftest links-and-strikes
  (let [leaf (-> (text/read-area {:t "go" :m [{:s 0 :e 2 :n "lk" :v [{:tp "ext" :url "https://example.com"}]} {:s 0 :e 2 :n "k" :v true}]} true)
                 :blocks first :leaves first)]
    (is (= [[:a {:href "https://example.com"}] :s] (:marks leaf)))))

(deftest a-title-is-plain-text
  (is (= "Hello world :smile:" (text/plain {:t "  Hello   world {{:smile:}} "})))
  (is (nil? (text/plain {:t "   "}))))
