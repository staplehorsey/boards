(ns editor.blockument.comment.state
  "Comments in a doc. A comment on the text is a thread attached to a tag, a
  :comment mark (with the tag's :id) on the text it is about; a discussion is
  a thread attached to the doc itself. Threads are the comment items of the
  doc (board.comment.state, whose open thread this shares): their first
  comment is attached to the tag or the doc, replies to the comment before.
  Original: editor.blockument.comment.state (add-draft, comment-tags,
  comment-tags-for, commentable-selection?, discussion-open?, root-content-comments,
  select-comment, deselect-comment) and common.comment.state.discussion
  (root-discussion-comments)."
  (:require [account.state.user :as user]
            [board.comment.state :as comments]
            [editor.core.model.nodes :as nodes]
            [editor.core.state.upd :as upd]
            [editor.core.views.input :as input]
            [items.state]
            [page.state]
            [uni.flow :as flow]))

(defn comment-mark
  "The mark of the text tag `tag-id` of doc `page-id`."
  [tag-id page-id]
  [:comment {:id tag-id :page page-id}])

(defn commentable-selection?
  "Whether the selection from `anchor` to `focus` can be commented on: some
  text of the doc is selected. Original: commentable-selection?."
  [o anchor focus]
  (boolean (and o (not= anchor focus)
                (some (fn [[id from to]]
                        (let [text (nodes/text (input/block-content o id))]
                          (not= from (or to (count text)))))
                      (upd/segments o (first (input/ordered o anchor focus)) (second (input/ordered o anchor focus)))))))

(defn- tag-id-of [mark] (when (and (vector? mark) (= :comment (first mark))) (:id (second mark))))

(defn tags-in
  "The ids of the comment tags in `content` (a doc's blocks)."
  [content]
  (into #{} (for [[_ block] content
                  leaf (nodes/leaves (:content block))
                  mark (:marks leaf)
                  :let [id (tag-id-of mark)]
                  :when id]
              id)))

(defn threads-for
  "The threads of doc `page-id` among its `children`: [{:root comment :tag-id id-or-nil}].
  A thread of a tag whose text is gone is not shown."
  [children tags]
  (for [root (comments/threads-in children)
        :let [at (get-in root [:data :attached-to-id])]
        :when (or (contains? tags at) (nil? at) (= at (:parent-id root)))]
    {:root root :tag-id (when (contains? tags at) at)}))

(flow/reg-sub ::comment-tags
              ;; The tags whose text is marked: those with an open (unresolved)
              ;; thread, and the resolved ones when they show. Original: comment-tags.
              (fn [{:keys [children tags show-resolved?]} _]
                (into #{} (comp (filter (fn [{:keys [root tag-id]}]
                                          (and tag-id (or show-resolved? (not (comments/resolved? root))))))
                                (map :tag-id))
                      (threads-for children tags)))
              (fn [page-id]
                {:children [:items.state/parent-children page-id]
                 :tags [::content-tags page-id]
                 :show-resolved? [::show-resolved-comments?]}))

(flow/reg-sub ::content-tags
              (fn [item _] (tags-in (get-in item [:data :content])))
              (fn [page-id] [:page.state/doc page-id]))

(flow/reg-sub ::text-threads
              ;; The threads on text, with the tag of each, oldest first. Original: root-content-comments.
              (fn [{:keys [children tags]} _]
                (vec (filter :tag-id (threads-for children tags))))
              (fn [page-id]
                {:children [:items.state/parent-children page-id]
                 :tags [::content-tags page-id]}))

(flow/reg-sub ::discussion-threads
              ;; The first comments of the doc's discussion threads, oldest first.
              ;; Original: root-discussion-comments.
              (fn [children page-id]
                (vec (filter #(= page-id (get-in % [:data :attached-to-id])) (comments/threads-in children))))
              (fn [page-id] [:items.state/parent-children page-id]))

(flow/reg-sub ::discussion-composing?
              ;; Whether the first comment of a discussion thread is being written. Original: discussion-open?.
              (fn [open page-id] (boolean (and open (= page-id (:object-id open)) (nil? (:tag-id open)) (nil? (:thread-id open)))))
              (fn [_page-id] [:board.comment.state/open]))

(flow/reg-sub ::open-tag-id
              (fn [open _] (:tag-id open))
              (fn [_page-id] [:board.comment.state/open]))

(defn- map-block-contents
  "`o` with `f` applied to the content of each block."
  [o f]
  (reduce (fn [o id] (update-in o [:data :content id :content] f)) o (keys (get-in o [:data :content]))))

(defn remove-tag
  "`o` without the marks of tag `tag-id`."
  [o tag-id]
  (map-block-contents o (fn [content]
                          (nodes/build (for [leaf (nodes/leaves content)]
                                         (update leaf :marks (fn [ms] (filterv #(not= tag-id (tag-id-of %)) ms))))))))

(defn add-comment
  "Starts a comment on the selected text: it is marked, and the box of its
  first comment opens. Original: add-draft (from the context bar's Add
  comment)."
  [db vk object-id anchor focus]
  (let [o (input/object db vk object-id)]
    (if-not (commentable-selection? o anchor focus)
      db
      (let [tag-id (random-uuid)
            [start end] (input/ordered o anchor focus)
            marked (reduce (fn [o [id from to]]
                             (update-in o [:data :content id :content] #(nodes/set-mark % from to (comment-mark tag-id object-id) true)))
                           o (upd/segments o start end))]
        (-> (input/save-object (input/before-edit db o nil) vk marked)
            (assoc ::input/caret end)
            (assoc :board.comment.state/open {:object-id tag-id :tag-id tag-id :thread-id nil :reply? false}))))))

(flow/reg-event ::add-comment add-comment)

(defn give-up-comment
  "Drops the first comment being written: its text is unmarked again."
  [db vk page-id]
  (let [{:keys [tag-id thread-id]} (:board.comment.state/open db)
        o (input/object db vk page-id)]
    (cond-> (dissoc db :board.comment.state/open)
      (and tag-id (nil? thread-id) o) (as-> db (input/save-object db vk (remove-tag o tag-id))))))

(flow/reg-event ::give-up-comment give-up-comment)

(defn start-discussion
  "Opens the box of a new thread of the doc's discussion. Original: the
  page's discussion prompt."
  [db page-id]
  (assoc db :board.comment.state/open {:object-id page-id :tag-id nil :thread-id nil :reply? false}))

(flow/reg-event ::start-discussion start-discussion)

(defn start-thread-reply
  "Opens the reply box of discussion thread `root-id`."
  [db page-id root-id]
  (assoc db :board.comment.state/open {:object-id page-id :tag-id nil :thread-id root-id :reply? true}))

(flow/reg-event ::start-thread-reply start-thread-reply)

;; The comments menu of the titlebar: whether resolved comments show, and
;; whether every comment sends a notification (the user's settings).
(flow/reg-sub ::show-resolved-comments?
              (fn [data] (boolean (get-in data [:doc :show-resolved-comments])))
              [::user/user-data []])

(flow/reg-sub ::notify-all-comments?
              (fn [data] (let [v (get-in data [:doc :notify-all-comments])] (if (nil? v) true (boolean v))))
              [::user/user-data []])

(defn set-show-resolved-comments [db on?] (user/update-user-data db [:doc :show-resolved-comments] (boolean on?)))
(defn set-notify-all-comments [db on?] (user/update-user-data db [:doc :notify-all-comments] (boolean on?)))

(flow/reg-event ::set-show-resolved-comments set-show-resolved-comments)
(flow/reg-event ::set-notify-all-comments set-notify-all-comments)

(defn open-tag
  "Opens the thread of the commented text `tag-id`. Original: select-comment."
  [db page-id tag-id]
  (if-let [{:keys [root]} (some #(when (= tag-id (:tag-id %)) %) (flow/sub db ::text-threads page-id))]
    (-> (comments/open-thread db (:item-id root))
        (assoc-in [:board.comment.state/open :tag-id] tag-id))
    db))

(flow/reg-event ::open-tag open-tag)

(defn close
  "Closes the open box. Original: deselect-comment."
  [db]
  (dissoc db :board.comment.state/open))

(flow/reg-event ::close close)
