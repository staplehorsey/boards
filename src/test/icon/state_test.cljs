(ns icon.state-test
  (:require [cljs.test :refer [deftest is testing]]
            [icon.state :as icon]
            [uni.flow :as flow]))

(def index
  #js {"set-index" #js ["1" "2"]
       "sets" #js {"1" #js ["Animals" #js ["cat" "dog" "bird"] #js ["c" "g" "o"]]
                   "2" #js ["Shapes" #js ["star" "circle" "heart"] #js ["o"]]}
       "tags" #js {"pet" #js ["cat" "dog"] "star" #js ["star"] "starfish" #js ["star"] "love" #js ["heart"]}
       "icons" #js {"cat" #js ["c24-0" "o24-0"] "dog" #js ["c24-0" "g24-0" "o24-0"] "bird" #js ["o24-0"]
                    "star" #js ["o24-0" "o48-1" "g24-0"] "circle" #js ["o24-0"] "heart" #js ["o24-0" "g24-0"]}
       "aliases" #js {"kitty" "cat" "dog" "ignored"}
       "group-labels" #js {} "grouped-sets" #js []
       "descriptions" #js {"cat" "Cat" "star" "Star"}
       "partitions" #js {"o24-0" "/s/o.json" "g24-0" "/s/g.json" "c24-0" "/s/c.json" "o48-1" "/s/o48.json"}})

(def db (icon/init-from-index {} index))

(deftest index-conversion
  (is (= [:1 :2] (flow/sub db ::icon/set-index)))
  (is (= ["Animals" #{"cat" "dog" "bird"} #{"c" "g" "o"}] (get (flow/sub db ::icon/sets) :1)))
  (is (= #{"cat" "dog"} (get (flow/sub db ::icon/tags) "pet")))
  (testing "an alias is the icon it names, unless it is an icon itself"
    (is (= ["c24-0" "o24-0"] (flow/sub db ::icon/icon-versions "kitty")))
    (is (= ["c24-0" "g24-0" "o24-0"] (flow/sub db ::icon/icon-versions "dog"))))
  (is (true? (flow/sub db ::icon/index-loaded?)))
  (is (false? (flow/sub {} ::icon/index-loaded?))))

(deftest match-icon-picks-the-partition-of-the-deco
  (is (= {:icon-name "dog" :icon-type "g" :source-size 24 :partition "g24-0" :partition-url "/s/g.json"}
         (flow/sub db ::icon/match-icon "dog" {:size 16 :deco :fill})))
  (testing "the smallest size that is big enough, else the biggest"
    (is (= "o48-1" (:partition (flow/sub db ::icon/match-icon "star" {:size 40 :deco :outline}))))
    (is (= "o48-1" (:partition (flow/sub db ::icon/match-icon "star" {:size 100 :deco :outline}))))
    (is (= "o24-0" (:partition (flow/sub db ::icon/match-icon "star" {:size 16 :deco :outline})))))
  (testing "another style stands in for one the icon lacks"
    (is (= "o24-0" (:partition (flow/sub db ::icon/match-icon "cat" {:size 24 :deco :fill}))))
    (is (= "c24-0" (:partition (flow/sub db ::icon/match-icon "cat" {:size 24 :deco :multicolor})))))
  (is (nil? (flow/sub db ::icon/match-icon "nothing" {:size 24 :deco :fill}))))

(defn- searched [db q] (icon/search db :icon-picker/test q :instant? true))

(deftest search-lists-icons-of-the-tags
  (let [db (icon/reset-tool db :icon-picker/test :deco :outline)]
    (is (= ["Animals" "Shapes"] (map :label (flow/sub db ::icon/filtered-sets :icon-picker/test)))
        "without a search: the sets, and no icons (nothing is recent)")
    (is (empty? (flow/sub db ::icon/filtered-icons :icon-picker/test)))
    (testing "a search word matches the start of tags and names"
      (let [db (searched db "star")]
        (is (= ["star"] (map :icon-name (flow/sub db ::icon/filtered-icons :icon-picker/test))))
        ;; The first search focuses the first of the sets that were listed before it (as the original's
        ;; update-filters reads the sets of the previous search); the next one, the first icon.
        (is (= {:type :set :id :1} (flow/sub db ::icon/focused-item :icon-picker/test)))
        (is (= {:type :icon :id {:icon-name "star"}}
               (flow/sub (searched db "star") ::icon/focused-item :icon-picker/test)))))
    (testing "all the words must match"
      (is (= ["cat"] (map :icon-name (flow/sub (searched db "pet cat") ::icon/filtered-icons :icon-picker/test)))))
    (testing "sets matching the search come first and are focused"
      (let [db (searched db "ani")]
        (is (= ["Animals"] (map :label (flow/sub db ::icon/filtered-sets :icon-picker/test))))
        (is (= {:type :set :id :1} (flow/sub db ::icon/focused-item :icon-picker/test)))))))

(deftest sets-and-decos
  (let [db (icon/reset-tool db :icon-picker/test :deco :multicolor)]
    (is (= ["Animals"] (map :label (flow/sub db ::icon/filtered-sets :icon-picker/test)))
        "only the sets with icons in the deco")
    (let [db (icon/set-selected-set-id db :icon-picker/test :1)]
      (is (= ["cat" "dog"] (map :icon-name (flow/sub db ::icon/filtered-icons :icon-picker/test)))
          "the icons of the set (bird has only outline: filtered out for multicolor)")
      (is (nil? (flow/sub db ::icon/filtered-sets :icon-picker/test)))
      (let [db (icon/set-icon-deco db :icon-picker/test :outline)]
        (is (= ["bird" "cat" "dog"] (map :icon-name (flow/sub db ::icon/filtered-icons :icon-picker/test))))))))

(deftest recent-icons
  (let [db (-> db
               (icon/add-recent-icons ["cat" "dog"])
               (icon/add-recent-icons ["bird" "cat"]))]
    (is (= ["bird" "cat" "dog"] (flow/sub db ::icon/recent-icons)) "the newest first, once each")
    (let [db (-> (assoc-in db [::icon/root ::icon/max-recent-icons] 2) (icon/add-recent-icons ["star"]))]
      (is (= ["star" "bird"] (flow/sub db ::icon/recent-icons))))
    (testing "an empty search shows the recent icons"
      (let [db (icon/reset-tool db :icon-picker/test :deco :outline)]
        (is (= ["bird" "cat" "dog"] (map :icon-name (flow/sub db ::icon/filtered-icons :icon-picker/test))))))))

(deftest keyboard-focus-moves-over-sets-and-icons
  (let [db (-> (icon/add-recent-icons db ["cat" "dog" "bird" "star" "heart"])
               (icon/reset-tool :icon-picker/test :deco :outline))
        focused #(flow/sub % ::icon/focused-item :icon-picker/test)
        move #(icon/move-focused-item %1 :icon-picker/test %2 2)]
    (let [db (icon/set-focused-item db :icon-picker/test {:type :icon :id {:icon-name "heart"}})]
      (is (= "star" (get-in (focused (move db :left)) [:id :icon-name])))
      (is (= {:type :set :id :1} (focused (move db :right))) "after the icons come the sets")
      (is (= "bird" (get-in (focused (move db :up)) [:id :icon-name])) "a row is cols icons"))
    (testing "from the first row up to the sets below the icons: down goes to the first set"
      (let [db (icon/set-focused-item db :icon-picker/test {:type :icon :id {:icon-name "heart"}})]
        (is (= {:type :set :id :1} (focused (move db :down))))))))

(deftest rendered-icon
  (let [db (-> db (assoc-in [::icon/root ::icon/partitions "o24-0"]
                            {:star [:g {:fill "none" :stroke "#444" :id "a"} [:path {:d "M0 0" :clip-path "url(#a)"}]]}))
        svg (flow/sub db ::icon/rendered "star" {:size 16 :deco :outline :color "red"})]
    (is (= :svg (first svg)))
    (is (= "0 0 24 24" (:viewBox (second svg))))
    (is (= 16 (:width (second svg))))
    (testing "the glyph color replaces #444 and the ids are made unique"
      (let [[_ _ _ [_ g-attrs [_ path-attrs]]] svg]
        (is (= "red" (:stroke g-attrs)))
        (is (= "a-star" (:id g-attrs)))
        (is (= "url(#a-star)" (:clip-path path-attrs)))))
    (testing "a multicolor icon keeps its colors"
      (let [db (assoc-in db [::icon/root ::icon/partitions "c24-0"] {:cat [:g {:stroke "#444"}]})]
        (is (= "#444" (get-in (flow/sub db ::icon/rendered "cat" {:size 16 :deco :multicolor :color "red"}) [3 1 :stroke])))))))
