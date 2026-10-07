(ns editor.ref.plugins.display-as-menu.state-test
  (:require [cljs.test :refer [deftest is]]
            [editor.core.views.input :as input]
            [editor.ref.plugins.display-as-menu.state :as state]
            [items.state :as items]))

(def draft-id #uuid "00000000-0000-4000-8000-0000000000dd")
(def block-id #uuid "00000000-0000-4000-8000-0000000000de")
(def board-id #uuid "00000000-0000-4000-8000-0000000000bb")
(def vk {:draft-id draft-id})
(def content ["see " [:ref {:item-id board-id} "Roadmap"] "!"])

(def db
  (-> {}
      (items/upsert-item {:item-id board-id :item-type :file :parent-id #uuid "00000000-0000-4000-8000-0000000000cc"
                          :data {:file-type :board :title "Roadmap"}})
      (assoc-in [::input/drafts draft-id]
                {:item-id draft-id :data {:object-type :comment :content {block-id {:tag :p :idx "1" :content content}}}})))

(defn- caret-at [offset] (state/selection-changed db draft-id vk [block-id offset] [block-id offset]))

(deftest the-menu-opens-with-the-caret-in-a-mention-of-an-item
  (is (= {:start 4 :end 11 :item-id board-id} (select-keys (state/ref-at content 8) [:start :end :item-id])))
  (is (some? (state/ref-at content 11)) "at its end")
  (is (nil? (state/ref-at content 4)) "not before it")
  (is (nil? (state/ref-at content 12)) "nor after it")
  (is (nil? (state/ref-at ["@Ann " [:ref {:user-id "u"} "@Ann"]] 7)) "a person's mention has none"))

(deftest the-caret-moving-opens-and-closes-it
  (is (some? (::state/at (caret-at 8))))
  (is (nil? (::state/at (caret-at 2))))
  (is (nil? (::state/at (state/selection-changed db draft-id vk [block-id 4] [block-id 9]))) "not with a selection"))

(deftest showing-it-as-its-title-leaves-plain-text
  (let [db (state/choose (caret-at 8) :title)]
    (is (= ["see Roadmap!"] (get-in db [::input/drafts draft-id :data :content block-id :content])))
    (is (nil? (::state/at db)))))

(deftest a-workspace-link-is-as-it-is
  (is (= content (get-in (state/choose (caret-at 8) :workspace-link) [::input/drafts draft-id :data :content block-id :content]))))

(deftest embedding-takes-the-mention-out-and-adds-an-embed-block-after-the-text
  (let [db (state/choose (caret-at 8) :embed)
        blocks (get-in db [::input/drafts draft-id :data :content])
        embed (first (filter #(= :embed (:tag %)) (vals blocks)))]
    (is (= ["see !"] (:content (get blocks block-id))))
    (is (= board-id (:item-id embed)))
    (is (> (compare (:idx embed) "1") 0) "after it")))

(deftest a-mention-alone-in-its-block-becomes-the-embed
  (let [db (-> db
               (assoc-in [::input/drafts draft-id :data :content block-id :content] [[:ref {:item-id board-id} "Roadmap"]])
               (state/selection-changed draft-id vk [block-id 3] [block-id 3])
               (state/choose :embed))
        blocks (get-in db [::input/drafts draft-id :data :content])]
    (is (= 1 (count blocks)))
    (is (= {:tag :embed :idx "1" :item-id board-id :content []} (get blocks block-id)))))

(def link-content ["go " [:a {:href "https://example.com/a" :display :url} "https://example.com/a"] " now"])

(def link-db
  (assoc-in db [::input/drafts draft-id :data :content block-id :content] link-content))

(defn- link-caret [offset] (state/selection-changed link-db draft-id vk [block-id offset] [block-id offset]))

(deftest a-link-shown-as-its-address-has-the-view-options
  (is (= :link (:kind (state/ref-at link-content 10))))
  (is (= ["View as URL" "View as title" "View as card"] (map second (state/options-of (::state/at (link-caret 10))))))
  (is (= :url (state/current-option (::state/at (link-caret 10)))))
  (is (nil? (state/ref-at ["go " [:a {:href "https://example.com/a"} "https://example.com/a"]] 5)) "a link made in the link menu has none")
  (is (= :title (state/current-option (state/ref-at ["go " [:a {:href "https://example.com/a" :display :title} "A page"]] 5)))))

(deftest a-link-viewed-as-a-card-becomes-an-embed-block
  (let [db (state/choose (link-caret 10) :card)
        blocks (get-in db [::input/drafts draft-id :data :content])
        embed (first (filter #(= :embed (:tag %)) (vals blocks)))]
    (is (= ["go  now"] (:content (get blocks block-id))))
    (is (= "https://example.com/a" (:url embed)))))

(deftest a-link-takes-the-text-of-the-page-title
  (let [db (state/set-link-text link-db vk draft-id block-id "https://example.com/a" "Example page" :title)
        [_ attrs text] (get-in db [::input/drafts draft-id :data :content block-id :content 1])]
    (is (= "Example page" text))
    (is (= {:href "https://example.com/a" :enrich-status :enriched :display :title} attrs))))

