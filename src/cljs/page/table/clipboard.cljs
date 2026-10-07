(ns page.table.clipboard
  "Copying, cutting and pasting the selected cells of a table in a doc: the
  same text and :table-hiccup payload as a board's table (board.table.clipboard),
  taken from and put into the table's row items. Original: the table's copy and
  paste (the :table-hiccup of the clipboard's whi payload; common.table.*)."
  (:require [board.table.clipboard :as clipboard]
            [uni.flow :as flow]))

(defn payload
  "{:text :html} for the selected cells of table `id`, nil without any."
  [db id]
  (clipboard/payload-of db id))

(flow/reg-event ::clear (fn [db id] (clipboard/clear-of db id)))

(flow/reg-event ::paste
                ;; Puts `data` ({:html :text} of the clipboard) into the cells from the selected one on.
                (fn [db id data] (or (clipboard/paste-into db id data) db)))
