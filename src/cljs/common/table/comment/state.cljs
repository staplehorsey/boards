(ns common.table.comment.state
  "Comments on the cells of a table, on a board or in a doc. A cell's comment
  is a thread attached to the pair [row-id col-id] (the row an item of the
  table's head), which board.comment.model/target-object resolves to the
  table. A table with one cell selected is commented on at that cell, else as
  a whole. Original: common.table.comment.state (cell-comments, add-draft,
  select-comment, selected-cell-comment?; main.js:386519-403089)."
  (:require [board.comment.model :as model]
            [common.table.selection.state :as selection]
            [items.state :as items]
            [uni.flow :as flow]))

(defn cell-target
  "[row-id col-id] of the only cell selected in table `table-id`, else nil."
  [db table-id]
  (selection/single-cell db table-id))

(defn target
  "What a comment on table `table-id` is attached to: its selected cell, or
  the table."
  [db table-id]
  (or (cell-target db table-id) table-id))

(defn cell-target? [db attached-to-id]
  (and (vector? attached-to-id)
       (= :tb-row (:item-type (items/get-item db (first attached-to-id))))))

(flow/reg-sub ::doc-threads
              ;; The threads on the cells of the tables of doc `page-id`, oldest first.
              (fn [children _page-id]
                (vec (filter #(let [at (get-in % [:data :attached-to-id])]
                                (and (vector? at) (= :tb-row (:item-type (get children (first at))))))
                             (model/threads-in children))))
              (fn [page-id] [:items.state/parent-children page-id]))
