(ns editor.core.state.upd
  "Changes to the editor's content at its selection. Original:
  editor.core.state.upd."
  (:require [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [uni.flow :as flow]))

(defn- segments
  "The part of each block from `start` to `end`: [[id from to] …], `to`
  nil for the rest of the block."
  [o [sid soff] [eid eoff]]
  (let [blocks (input/sorted-blocks o)
        i (input/block-index blocks sid)
        j (input/block-index blocks eid)]
    (for [k (range i (inc j))
          :let [id (first (nth blocks k))]]
      [id (if (= k i) soff 0) (when (= k j) eoff)])))

(defn wrapped?
  "Whether all the text from `anchor` to `focus` has `mark` (at a caret:
  whether typed text would). Original: :editor.selection.state/wrapped? (gGb)."
  [db o mark anchor focus]
  (if (= anchor focus)
    (boolean (some #(= mark (nodes/mark-key %)) (input/marks-for db o anchor)))
    (let [[start end] (input/ordered o anchor focus)
          segs (remove (fn [[id from to]] (= from (or to (count (nodes/text (get-in o [:data :content id :content]))))))
                       (segments o start end))]
      (and (seq segs)
           (every? (fn [[id from to]]
                     (let [c (get-in o [:data :content id :content])]
                       (nodes/wrapped? c from (or to (count (nodes/text c))) mark)))
                   segs)))))

(defn toggle-wrap-selection
  "Marks the selected text `mark`, or unmarks it when it all has it. At a
  caret the mark goes on (or off) for the text typed there next.
  Original: toggle-wrap-selection (EU, ZDm)."
  [db vk object-id mark anchor focus]
  (if-let [o (input/object db vk object-id)]
    (let [on? (not (wrapped? db o mark anchor focus))]
      (if (= anchor focus)
        (let [current (input/marks-for db o anchor)]
          (assoc db ::input/pending-marks
                 {:pos anchor :marks (if on?
                                       (conj (vec current) mark)
                                       (filterv #(not= mark (nodes/mark-key %)) current))}))
        (let [[start end] (input/ordered o anchor focus)
              o (reduce (fn [o [id from to]]
                          (update-in o [:data :content id :content] nodes/set-mark from to mark on?))
                        o (segments o start end))]
          (-> (input/save-object db vk o)
              (assoc ::input/caret {:anchor anchor :focus focus})))))
    db))

(flow/reg-event ::toggle-wrap-selection toggle-wrap-selection)
