(ns page.model-test
  (:require [cljs.test :refer [deftest is testing]]
            [clojure.string :as str]
            [page.model :as model]))

(defn- round-trip [content]
  (model/tokens->content (model/nodes->tokens (model/tokens->nodes nil (model/content->tokens content)))))

(deftest text-is-a-character-per-node
  (let [nodes (model/tokens->nodes nil (model/content->tokens ["Hi!"]))]
    (is (= ["H" "i" "!"] (vals nodes)))
    (is (sorted? nodes))
    (is (= 3 (count (set (keys nodes)))) "each under a key of its own")
    (is (= (keys nodes) (sort (keys nodes))) "keys sort the text")))

(deftest a-letter-of-two-units-is-one-node
  (is (= ["a" "😄" "b"] (model/nodes->tokens (model/tokens->nodes nil (model/content->tokens ["a😄b"]))))))

(deftest marks-are-a-pair-of-nodes
  (let [tokens (model/content->tokens ["plain " [:b "bold"] "!"])
        [open close] (filter map? tokens)]
    (is (= :b (:tag open)))
    (is (= (:dep open) (:dep close) (:close close)))
    (is (not (contains? open :close)))
    (is (= ["p" "l" "a" "i" "n" " " open "b" "o" "l" "d" close "!"] tokens))))

(deftest content-comes-back-as-it-went
  (doseq [content [[] ["text"] ["plain " [:b "bold"] " " [:i "it"] "!"]
                   ["a " [:b "b " [:i "both"] " " [:i "i"]] " c"]
                   [[:a {:href "https://x.test"} "link"] " and " [:ref {:user-id "u1"} "@Ann"]]
                   ["one" [:soft-return] "two"]
                   [[:comment {:id "t" :page "p"} "marked"]]]]
    (testing (pr-str content)
      (is (= content (round-trip content))))))

(deftest a-link-has-its-attributes-in-its-node
  (let [open (first (filter map? (model/content->tokens [[:a {:href "https://x.test"} "link"]])))]
    (is (= {:tag :a :href "https://x.test"} (dissoc open :dep)))))

(deftest marks-may-overlap-in-the-nodes
  ;; Bold from the 2nd letter to the 3rd, italic from the 3rd to the 4th.
  (let [nodes (into (sorted-map)
                    (map vector ["1" "2" "3" "4" "5" "6"]
                         ["a" {:tag :b :dep 1} "b" {:tag :i :dep 2} "c" {:close 1 :dep 1 :tag :b}]))
        content (model/tokens->content (model/nodes->tokens nodes))]
    (is (= ["a" [:b "b" [:i "c"]]] content))))

(deftest only-what-changed-gets-new-keys
  (let [old (model/tokens->nodes nil (model/content->tokens ["hello world"]))
        typed (model/tokens->nodes old (model/content->tokens ["hello, world"]))
        deleted (model/tokens->nodes old (model/content->tokens ["hello"]))]
    (is (= "hello, world" (str/join (vals typed))))
    (is (= 1 (count (remove (set (keys old)) (keys typed)))) "one new key")
    (is (every? #(contains? typed %) (keys old)) "the others stay")
    (is (= (take 5 (keys old)) (keys deleted)))
    (is (= old (model/tokens->nodes old (model/content->tokens ["hello world"]))) "nothing changed: the same nodes")))

(deftest a-mark-keeps-its-id-while-its-text-changes
  (let [old (model/tokens->nodes nil (model/content->tokens ["a " [:b "bold"] " z"]))
        dep (:dep (first (filter map? (vals old))))
        edited (model/tokens->nodes old (model/content->tokens ["a " [:b "bolder"] " z"]))]
    (is (= #{dep} (set (map :dep (filter map? (vals edited))))))
    (is (= ["a " [:b "bolder"] " z"] (model/tokens->content (model/nodes->tokens edited))))))

(deftest a-block-is-its-data-and-its-nodes
  (let [block {:tag :ul :idx "12/x/" :indent 1 :content ["item " [:b "one"]]}
        data (model/block->data nil block)]
    (is (= #{:tag :idx :indent :nodes} (set (keys data))))
    (is (= block (model/data->block data)))))

(deftest a-title-is-a-plain-map-of-characters
  (let [data (model/title-data {:file-type :page} "My title")]
    (is (= "My title" (:title data)))
    (is (= "My title" (model/title-text (:nodes data))))
    (is (map? (:nodes data)))
    (is (not (sorted? (:nodes data))))
    (is (not (contains? (model/title-data data "") :nodes)))
    (testing "what was typed is kept: a space after the last word is part of the nodes, not of the title"
      (let [typed (model/title-data {} (model/normalize-title "My ") "My ")]
        (is (= "My" (:title typed)))
        (is (= "My " (model/title-text (:nodes typed))))))))

(deftest a-doc-with-content-becomes-a-file-and-its-blocks
  (let [id1 #uuid "00000000-0000-4000-8000-000000000001"
        id2 #uuid "00000000-0000-4000-8000-000000000002"
        id3 #uuid "00000000-0000-4000-8000-000000000003"
        item {:item-id #uuid "00000000-0000-4000-8000-0000000000aa" :item-type :file :parent-id :sec
              :data {:file-type :page :title "old"
                     :content {id1 {:tag :title :idx "1" :content ["Title"]}
                               id2 {:tag :p :idx "12" :content ["one"]}
                               id3 {:tag :p :idx "13" :content []}}}}
        [file blocks] (model/upgrade item)]
    (is (model/old-page? item))
    (is (not (model/old-page? file)))
    (is (= "Title" (get-in file [:data :title])))
    (is (= "Title" (model/title-text (get-in file [:data :nodes]))))
    (is (not (contains? (:data file) :content)))
    (is (= [id2 id3] (map :item-id blocks)))
    (is (every? #(and (= :block (:item-type %)) (= (:item-id file) (:parent-id %))) blocks))
    (is (= ["one"] (:content (model/data->block (:data (first blocks))))))))

(deftest a-new-doc-gets-the-empty-paragraph-it-ends-with
  (let [[file blocks] (model/upgrade {:item-id #uuid "00000000-0000-4000-8000-0000000000aa" :item-type :file
                                      :data {:file-type :page :content {:t {:tag :title :content []}}}})]
    (is (= 1 (count blocks)))
    (is (= :p (get-in (first blocks) [:data :tag])))
    (is (= {} (get-in (first blocks) [:data :nodes])))
    (is (= "" (get-in file [:data :title])))))

(deftest the-empty-paragraph-of-an-upgrade-has-an-id-of-the-docs
  (let [item {:item-id #uuid "12345678-0000-4000-8000-0000000000aa" :item-type :file
              :data {:file-type :page :content {:t {:tag :title :content []}}}}
        ids (fn [] (map :item-id (second (model/upgrade item))))]
    (is (= (ids) (ids)) "the same every time")
    (is (not= (:item-id item) (first (ids))))
    (is (not= (ids) (map :item-id (second (model/upgrade (assoc item :item-id #uuid "12345678-0000-4000-8000-0000000000bb"))))))))
