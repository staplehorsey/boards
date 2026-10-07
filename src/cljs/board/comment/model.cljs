(ns board.comment.model
  "What comments are, without the app: the threads among a board's items, a
  thread's replies, what is visible and unread, where a badge sits, and a
  comment's plain text. Original: board.comment.state's selectors and
  common.comment.model.
  A comment is an item {:item-type :comment :data {:attached-to-id :content
  :published :user-id :pos :resolved …}}."
  (:require [board.table.model :as table-model]
            [clojure.string :as str]))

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

(defn target-id
  "The object a comment's :attached-to-id is on: the id itself, or for a part
  of a compound object (a sequence diagram's participant or event) the first
  of its [object-id part-id]. Original: MCh makes the pair, UCh and TCh read it."
  [attached-to-id]
  (if (vector? attached-to-id) (first attached-to-id) attached-to-id))

(defn target-object
  "The object a comment attached to `attached-to-id` is on, among `children`:
  the object itself, the compound of one of its parts, or for a cell of a
  table ([row-id col-id], the row an item of the table's head) the table.
  Original: the table comments' target (common.table.comment.state)."
  [children attached-to-id]
  (let [item (get children (target-id attached-to-id))]
    (if (= :tb-row (:item-type item))
      (let [head-id (get-in item [:data :head-id])]
        (first (filter #(and (= :object (:item-type %)) (not (:deleted %))
                             (= head-id (get-in % [:data :head-id])))
                       (vals children))))
      item)))

(defmulti sub-object-anchor
  "Where a thread's badge sits on part `part-id` of compound `object`, or nil
  when it has no such part. Original: sub-object-comment-position (TCh)."
  (fn [object _part-id] (get-in object [:data :object-type])))
(defmethod sub-object-anchor :default [_ _] nil)

(defmulti sub-object-target
  "What a comment placed at board point `pos` on compound `object` is
  attached to when `pos` is on one of its parts: [object-id part-id]; nil
  otherwise. Original: the comment target of a :sequence-diagram (mbn, OCh)."
  (fn [object _pos] (get-in object [:data :object-type])))
(defmethod sub-object-target :default [_ _] nil)

(defn anchor
  "Where a thread's badge sits on the board: the top right of the object it is
  on (of the part, when `data`'s :attached-to-id is a part), or the point it
  was placed at. Original: O5b."
  [object data]
  (if object
    (if (vector? (:attached-to-id data))
      (if (= :fresh-table (get-in object [:data :object-type]))
        ;; A cell of a table: the badge sits at the cell's bottom left.
        (let [[row-id col-id] (:attached-to-id data)]
          (when (and (get-in object [:data :rows row-id]) (get-in object [:data :cols col-id]))
            (let [{:keys [x y height]} (table-model/cell-rect object row-id col-id)]
              {:x (+ x 17) :y (- (+ y height) 3)})))
        (sub-object-anchor object (second (:attached-to-id data))))
      (let [{:keys [x y width]} (get-in object [:data :rect])] {:x (+ x width) :y y}))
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
