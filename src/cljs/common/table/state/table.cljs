(ns common.table.state.table
  "The table of an id, for the table engine: a board's table is its object, a
  doc's table is its head item laid out as the engine takes a table
  (page.table.model/engine-table). Original: the engine's table state, which
  the page and the board each fill from their items."
  (:require [items.state :as items]
            [page.table.model :as doc]))

(defn doc-table?
  "Whether `id` is the head of a table in a doc."
  [db id]
  (doc/head? (items/get-item db id)))

(defn table
  "The table `id` (a board table's object, or a doc table's head as an engine
  table), or nil."
  [db id]
  (let [item (items/get-item db id)]
    (if (doc/head? item)
      (doc/engine-table item (items/children db (:parent-id item)))
      item)))
