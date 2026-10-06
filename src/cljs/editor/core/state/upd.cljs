(ns editor.core.state.upd
  "Changes to the editor's content at its selection. Original:
  editor.core.state.upd."
  (:require [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [editor.smart-delimiters.model :as smart]
            [uni.flow :as flow]))

(defn segments
  "The part of each block from `start` to `end`: [[id from to] …], `to`
  nil for the rest of the block (none when either block has gone)."
  [o [sid soff] [eid eoff]]
  (let [blocks (input/sorted-blocks o)
        i (input/block-index blocks sid)
        j (input/block-index blocks eid)]
    (when (and i j)
      (doall (for [k (range i (inc j))
                   :let [id (first (nth blocks k))]]
               [id (if (= k i) soff 0) (when (= k j) eoff)])))))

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
                          (update-in o [:data :content id :content]
                                     (fn [c]
                                       (let [c (nodes/set-mark c from to mark on?)]
                                         ;; Code keeps its quotes straight.
                                         (if (= :code mark)
                                           ((if on? smart/straighten smart/curl) c from to)
                                           c)))))
                        o (segments o start end))
              ;; The object's :marks are the marks all of the selected text has
              ;; (what a saved default style keeps). Original: iGb on add.
              o (assoc-in o [:data :marks]
                          (set (filter #(wrapped? db o % anchor focus) [:b :i :s :code :highlight])))]
          (-> (input/save-object (input/before-edit db (input/object db vk object-id) nil) vk o)
              (assoc ::input/caret {:anchor anchor :focus focus})))))
    db))

(flow/reg-event ::toggle-wrap-selection toggle-wrap-selection)

(defn selected-block-ids [o anchor focus]
  (let [[start end] (input/ordered o anchor focus)]
    (map first (segments o start end))))

(defn selection-block-tag
  "The tag all the selected blocks have (:p when mixed)."
  [o anchor focus]
  (let [tags (set (map #(get-in o [:data :content % :tag] :p) (selected-block-ids o anchor focus)))]
    (if (= 1 (count tags)) (first tags) :p)))

(defn set-block-tag-across-selection
  "Makes the selected blocks `tag` blocks. Original: Vhd (Uhd)."
  [db vk object-id tag anchor focus]
  (if-let [o (input/object db vk object-id)]
    (-> (input/save-object (input/before-edit db (input/object db vk object-id) nil) vk (let [o (reduce (fn [o id] (update-in o [:data :content id]
                                                                                         (fn [block]
                                                                                           (cond-> (assoc block :tag tag)
                                                                                             (#{:h1 :h2 :h3 :code-block} tag) (assoc :indent 0)
                                                                                             (and (= :code-block tag) (nil? (:syntax block))) (assoc :syntax :auto)
                                                                                             (and (= :checklist tag) (nil? (:checked? block))) (assoc :checked? false)))))
                                                 o (selected-block-ids o anchor focus))
                                       tags (set (map #(:tag (val %) :p) (get-in o [:data :content])))]
                                   ;; The tag all the blocks have.
                                   (cond-> o (= 1 (count tags)) (assoc-in [:data :only-block-tag] (first tags)))))
        (assoc ::input/caret {:anchor anchor :focus focus}))
    db))

(flow/reg-event ::set-block-tag-across-selection set-block-tag-across-selection)
