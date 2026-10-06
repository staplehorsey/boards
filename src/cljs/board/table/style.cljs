(ns board.table.style
  "How a table looks: its head style (plain, filled or alternating rows,
  or none), the body's, and their color, all kept in the table's head item.
  The last head style chosen is kept as the board's default. Original: the
  head and table styles of the :tb-head item (WFc, ZFc, RFc, XFc, mQi and tdf;
  main.js:209370-209420, 253595-253610, 335180)."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [items.state :as items]
            [items.state.ops :as ops]
            [uni.flow :as flow]))

(defn head-item
  "The :tb-head item of `table`."
  [db table]
  (items/get-item db (get-in table [:data :head-id])))

(defn deco-of
  "[head-deco table-deco] of `table`: :outline, :fill, :alt or :hide for the
  header, :outline or :fill for the body. Original: WFc and QFc."
  [db table]
  (let [head (head-item db table)]
    [(get-in head [:data :head-style :deco] :outline)
     (get-in head [:data :table-style :deco] :outline)]))

(defn color-of
  "The color of the header, or of the body when there is no header."
  [db table]
  (let [head (head-item db table)]
    (get-in head [:data :head-style :color]
            (if (= :hide (get-in head [:data :head-style :deco])) :white :silver))))

(defn- rendered [db id]
  (upd/update-object-f db id (fn [o] (render/render-object o (placeholder/render-context db (:parent-id o))))))

(defn- remember-head-style
  "The head style of the first of `ids` becomes the board's default for new
  tables. Original: sdf."
  [db ids]
  (let [table (items/get-item db (first ids))
        head-style (get-in (head-item db table) [:data :head-style])]
    (if head-style
      (ops/update-item db (:parent-id table) assoc-in [:data :table :default-head-style] head-style)
      db)))

(defn- update-heads
  "`f` applied to the head of each of the tables `ids`, the tables drawn
  again."
  [db ids f]
  (reduce (fn [db id]
            (if-let [head (head-item db (items/get-item db id))]
              (-> (upd/update-object db (f head))
                  (rendered id))
              db))
          db ids))

(defn set-head-deco
  "The header and body a table has: both decos at once. Original: mQi."
  [db ids head-deco table-deco]
  (-> (update-heads db ids #(-> %
                                (assoc-in [:data :head-style :deco] head-deco)
                                (assoc-in [:data :table-style :deco] table-deco)))
      (remember-head-style ids)))

(flow/reg-event ::set-color
                ;; The color of the header (or the body without one). Original: tdf.
                (fn [db ids color]
                  (-> (update-heads db ids #(assoc-in % [:data :head-style :color] color))
                      (remember-head-style ids)
                      (undo/reg-checkpoint :operation :undo/set-color))))
