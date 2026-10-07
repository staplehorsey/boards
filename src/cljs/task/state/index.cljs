(ns task.state.index
  "Where a task is referenced: the cards of other boards that show it and the
  docs that embed it. Built from the original's code (task.state.index:
  task-references-for-parent-id, item-ids-referencing-task-id,
  referencing-item-ids, referenced-task-container-ids, index-tasks;
  main.js:473806-473840); the offline reference never shows it. The
  original keeps an index of the references as items sync; here they are read
  off the items the app has loaded (a card is a :task object whose :task-ref
  names the task; a doc embeds a task in an :embed block item with its :item-id).
  A task's own card on its board (the one in its container's board) is not a
  reference of it."
  (:require [clojure.string :as str]
            [items.model :as model]
            [items.state :as items]
            [uni.flow :as flow]))

(defn task-from-url
  "The task item the link `url` goes to (an address of this app ending with
  the task's slug), or nil."
  [db url]
  (when-let [path (some-> url str str/trim not-empty (str/replace #"^https?://[^/]+" "") (str/split #"[?#]") first)]
    (let [slug (last (remove str/blank? (str/split path #"/")))
          short-id (last (str/split (or slug "") #"-"))]
      (when (seq short-id)
        (some #(when (and (= :task (:item-type %)) (not (:deleted %)) (= short-id (model/short-id (:item-id %)))) %)
              (items/all-items db))))))

(defn- home-file-id
  "The board `task` belongs to: its container's."
  [db task]
  (:parent-id (items/get-item db (:parent-id task))))

(defn- item-references
  "The tasks an item shows: [{:object-id :file-id :task-id}], one for a card
  (an :object of type :task), one for an embed block of a doc (a :block item
  whose data names a task)."
  [db o]
  (let [data (:data o)]
    (case (:item-type o)
      :object (when (and (= :task (:object-type data)) (get-in data [:task-ref :item-id]))
                [{:object-id (:item-id o) :file-id (:parent-id o) :task-id (get-in data [:task-ref :item-id])}])
      :block (when (and (= :embed (:tag data)) (:item-id data)
                        (= :task (:item-type (items/get-item db (:item-id data)))))
               [{:object-id (:item-id o) :file-id (:parent-id o) :task-id (:item-id data)}])
      nil)))

(defn references
  "Every reference to a task the loaded items hold: [{:object-id :file-id :task-id}]."
  [db]
  (->> (items/all-items db)
       (filter #(and (#{:object :block} (:item-type %)) (not (:deleted %))))
       (mapcat #(item-references db %))
       (remove (fn [{:keys [file-id task-id]}]
                 (= file-id (some->> (items/get-item db task-id) (home-file-id db)))))))

(defn referencing-item-ids
  "The ids of the cards and embed blocks that show task `task-id` away from
  its own board."
  [db task-id]
  (set (keep #(when (= task-id (:task-id %)) (:object-id %)) (references db))))

(defn item-ids-referencing-task-id
  "The ids of the boards and docs that show task `task-id` away from its own board."
  [db task-id]
  (set (keep #(when (= task-id (:task-id %)) (:file-id %)) (references db))))

(defn task-references-for-parent-id
  "The tasks shown in file `file-id`: {task-id #{object-id}}."
  [db file-id]
  (reduce (fn [m {:keys [object-id task-id]}] (update m task-id (fnil conj #{}) object-id))
          {}
          (filter #(= file-id (:file-id %)) (references db))))

(defn referenced-task-container-ids
  "The task containers of the tasks shown in file `file-id` (its own is not in them)."
  [db file-id]
  (set (keep #(some-> (items/get-item db (:task-id %)) :parent-id)
             (filter #(= file-id (:file-id %)) (references db)))))

(flow/reg-sub ::item-ids-referencing-task-id item-ids-referencing-task-id)
(flow/reg-sub ::referencing-item-ids referencing-item-ids)
(flow/reg-sub ::task-references-for-parent-id task-references-for-parent-id)
(flow/reg-sub ::referenced-task-container-ids referenced-task-container-ids)
