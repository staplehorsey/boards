(ns editor.blockument.comment.state-test
  (:require [cljs.test :refer [deftest is testing]]
            [editor.blockument.comment.state :as s]
            [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [items.state :as items]
            [page.model :as model]
            [uni.flow :as flow]))

(def ^:private page-id #uuid "00000000-0000-4000-8000-000000000001")
(def ^:private block-id #uuid "00000000-0000-4000-8000-0000000000b1")
(def ^:private other-id #uuid "00000000-0000-4000-8000-0000000000b2")

(def ^:private page
  {:item-id page-id :item-type :file :parent-id :folder :data {:file-type :page}})

(defn- db [content & comments]
  (reduce items/upsert-item
          (-> {} (items/init-items-parent {:item-id :folder}) (items/init-items-parent page))
          (concat [page]
                  (map (fn [[id b]] (model/block-item page id (model/block->data nil b))) content)
                  comments)))

(defn- block [idx content] {:tag :p :idx idx :content content})

(deftest a-comment-marks-the-selected-text
  (let [d (db {block-id (block "1" ["Hello world"])})
        d (s/add-comment d {:file-id :folder :page? true} page-id [block-id 0] [block-id 5])
        content (get-in (input/object d {:file-id :folder :page? true} page-id) [:data :content block-id :content])
        [tag] (vec (s/tags-in {block-id {:content content}}))]
    (is (some? tag) "the text has a tag")
    (is (= [:comment {:id tag :page page-id}] (first (:marks (first (nodes/leaves content))))))
    (is (= "Hello world" (nodes/text content)))
    (is (= {:object-id tag :tag-id tag :thread-id nil :reply? false} (:board.comment.state/open d))
        "the box of its first comment is open")
    (testing "giving it up unmarks the text again"
      (let [d (s/give-up-comment d {:file-id :folder :page? true} page-id)]
        (is (empty? (s/tags-in (get-in (input/object d {:file-id :folder :page? true} page-id) [:data :content]))))
        (is (nil? (:board.comment.state/open d)))))))

(deftest nothing-selected-is-not-commentable
  (let [d (db {block-id (block "1" ["Hello"])})
        o (input/object d {:file-id :folder :page? true} page-id)]
    (is (not (s/commentable-selection? o [block-id 2] [block-id 2])))
    (is (s/commentable-selection? o [block-id 0] [block-id 3]))
    (is (= d (s/add-comment d {:file-id :folder :page? true} page-id [block-id 2] [block-id 2])))))

(defn- comment-item [id attached & {:as data}]
  {:item-id id :item-type :comment :parent-id page-id :data (merge {:attached-to-id attached :published (js/Date. 1)} data)})

(deftest threads-follow-their-text
  (let [tag #uuid "00000000-0000-4000-8000-0000000000a1"
        gone #uuid "00000000-0000-4000-8000-0000000000a2"
        content {block-id (block "1" [[:comment {:id tag :page page-id} "text"]])}
        d (db content
              (comment-item :c1 tag)
              (comment-item :c2 gone)
              (comment-item :c3 page-id)
              (comment-item :c4 :c1))]
    (testing "the tags in the text"
      (is (= #{tag} (flow/sub d ::s/content-tags page-id))))
    (testing "a thread of text that is gone is not shown; replies are not threads"
      (is (= [:c1] (map (comp :item-id :root) (flow/sub d ::s/text-threads page-id)))))
    (testing "the discussion's threads are those attached to the doc"
      (is (= [:c3] (map :item-id (flow/sub d ::s/discussion-threads page-id)))))
    (testing "only open threads light their text, resolved ones when they show"
      (is (= #{tag} (flow/sub d ::s/comment-tags page-id)))
      (let [resolved (db content (comment-item :c1 tag :resolved (js/Date. 2)))]
        (is (= #{} (flow/sub resolved ::s/comment-tags page-id)))
        (is (= #{tag} (flow/sub (assoc-in resolved [:user :data :doc :show-resolved-comments] true) ::s/comment-tags page-id)))))))

(deftest starting-a-discussion-and-a-reply
  (let [d (s/start-discussion {} page-id)]
    (is (= {:object-id page-id :tag-id nil :thread-id nil :reply? false} (:board.comment.state/open d)))
    (is (true? (flow/sub d ::s/discussion-composing? page-id)))
    (is (false? (flow/sub (s/start-thread-reply {} page-id :c3) ::s/discussion-composing? page-id))
        "a reply is not the first comment of a thread")))
