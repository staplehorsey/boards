(ns board.comment.model
  "What comments are, without the app: the threads among a board's items, a
  thread's replies, what is visible and unread, where a badge sits, and a
  comment's plain text. Original: board.comment.state's selectors and
  common.comment.model.
  A comment is an item {:item-type :comment :data {:attached-to-id :content
  :published :user-id :pos :resolved …}}."
  (:require [clojure.string :as str]))

(defn comment-item? [item] (= :comment (:item-type item)))

(defn published-ms [c]
  (let [t (get-in c [:data :published])]
    (if (and t (.-getTime ^js t)) (.getTime ^js t) 0)))

(defn comments-in
  "The live comments among `children` (a map of the board's items), oldest
  first."
  [children]
  (->> (vals children)
       (filter #(and (comment-item? %) (not (:deleted %))))
       (sort-by (juxt published-ms (comp str :item-id)))))

(defn threads-in
  "The first comments of the threads: those attached to an object or a
  point, not to a comment."
  [children]
  (let [all (comments-in children)
        ids (set (map :item-id all))]
    (remove #(contains? ids (get-in % [:data :attached-to-id])) all)))

(defn replies-in
  "The replies of the thread started by comment `root-id`, oldest first."
  [children root-id]
  (filter #(= root-id (get-in % [:data :attached-to-id])) (comments-in children)))

(defn resolved? [root] (some? (get-in root [:data :resolved])))

(defn thread-for-object-in
  "The first thread on object `object-id`."
  [children object-id]
  (first (filter #(= object-id (get-in % [:data :attached-to-id])) (threads-in children))))

(defn visible-threads
  "The threads whose badges show: resolved ones only while the user shows
  them or the thread is the open one. Original: pxd (visible-root-comment-heads)."
  [threads show-resolved? open-thread-id]
  (vec (remove #(and (resolved? %) (not show-resolved?) (not= (:item-id %) open-thread-id)) threads)))

(defn unread-count
  "How many comments of thread `root` and its `replies` the user hasn't read:
  those by others after the thread was last read (all, when it never was).
  Original: zpe with the read cursor (common.comment.state.read-cursor)."
  [root replies read-at me]
  (let [read-ms (when read-at (.getTime ^js read-at))]
    (count (filter (fn [c] (and (not= me (get-in c [:data :user-id]))
                                (or (nil? read-ms) (> (published-ms c) read-ms))))
                   (cons root replies)))))

(defn anchor
  "Where a thread's badge sits on the board: the top right of the object it is
  on, or the point it was placed at. Original: O5b."
  [object data]
  (if object
    (let [{:keys [x y width]} (get-in object [:data :rect])] {:x (+ x width) :y y})
    (:pos data)))

(defn- node-text [node]
  (cond (string? node) node
        (and (vector? node) (keyword? (first node)))
        (apply str (map node-text (if (map? (second node)) (drop 2 node) (rest node))))
        :else ""))

(defn content->text
  "The plain text of comment content: its blocks' strings, marks and
  mentions included."
  [content]
  (str/join "\n" (map node-text content)))

(defn mention-node
  "The inline element of a mention of `suggestion` ({:kind :user :user-id …
  :name} or {:kind :team :team-id …}), to put in a block's content:
  [:ref {:user-id id} \"@Name\"]."
  [{:keys [kind user-id team-id name]}]
  [:ref (if (= :team kind) {:team-id team-id} {:user-id user-id}) (str "@" name)])

(defn notified
  "The ids of the people a comment tells, from the recipients (the server's
  answer), besides the user and the people the comment mentions."
  [recipients user-id mentioned-ids]
  (->> (concat (:notified-ids recipients) mentioned-ids)
       (remove #(= % user-id))
       distinct
       vec))

(defn notified-text
  "What the composer says of who is told: \"No one\", their names (when `n`
  of them are known and up to three) or a count, then \"will be notified\".
  Original: XSh."
  [names n]
  (str (cond (zero? n) "No one"
             (and (<= n 3) (= n (count names)))
             (case n
               1 (first names)
               2 (str (first names) " and " (second names))
               (str (first names) ", " (second names) " and " (nth names 2)))
             :else (str n (if (= 1 n) " person" " people")))
       " will be notified"))
