(ns editor.selection.move
  "Moving and growing the editor's selection with the keyboard. The editor
  moves its own selection (left and right by character or word, up, down,
  Home and End by line, collapsing or extending it) and puts it back in the
  DOM; the page keys are the browser's. Original: editor.selection.move
  (keyboard-move kS, grow-selection g$).
  TODO(port): the orientation of right-to-left text, which the original
  measures; it keeps to the browser's moves."
  (:require [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [uni.flow :as flow]))

(def ^:private rtl-re (js/RegExp. "[\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFF]"))

(defn own-move?
  "Whether the editor moves the selection itself for a key: left or right
  by character or word, in text that reads left to right."
  [o direction unit anchor focus]
  (and (#{:backward :forward} direction)
       (#{:character :word} unit)
       (not-any? (fn [[id _]] (re-find rtl-re (nodes/text (input/block-content o id)))) [anchor focus])))

(defn keyboard-move
  "Moves the selection (from `anchor` to `focus`) one `unit` (:character or
  :word) `direction` (:backward or :forward): the focus moves, with the
  anchor when not `extend?`; a selection that isn't extended collapses to
  the side it moves to for a character. Moves by line (:up :down
  :line-start :line-end) go to `target`, the position the view found from
  the layout of the lines. Original: kS."
  [db vk object-id anchor focus direction unit extend? & [target]]
  (if-let [o (input/object db vk object-id)]
    (cond
      target
      (input/set-caret db (if extend? {:anchor anchor :focus target} target))

      (not (own-move? o direction unit anchor focus))
      db

      :else
      (let [[start end] (input/ordered o anchor focus)
            step (if (= :backward direction) input/prev-pos input/next-pos)
            u (if (= :word unit) :word :char)
            focus' (cond
                     extend? (step o focus u)
                     (and (not= start end) (= :char u)) (if (= :backward direction) start end)
                     :else (step o focus u))]
        (input/set-caret db (if extend? {:anchor anchor :focus focus'} focus'))))
    db))

(flow/reg-event ::keyboard-move keyboard-move)

(defn- block-range [o [id _]]
  [[id 0] [id (count (nodes/text (input/block-content o id)))]])

(defn- document-range [o]
  (let [blocks (input/sorted-blocks o)
        [first-id _] (first blocks)]
    [[first-id 0] (input/end-position o)]))

(defn grow-selection
  "Selects more: the block the selection is in, if it isn't all of it, else
  the whole text. Original: g$ (the first of the candidate ranges that
  contains the selection and is more than it)."
  [db vk object-id anchor focus]
  (if-let [o (input/object db vk object-id)]
    (let [[start end] (input/ordered o anchor focus)
          contains-more? (fn [[from to]]
                           (and (= [from to] (input/ordered o from to))
                                (= from (first (input/ordered o from start)))
                                (= to (second (input/ordered o to end)))
                                (not= [from to] [start end])))
          [from to] (first (filter contains-more?
                                   [[(first (block-range o start)) (second (block-range o end))]
                                    (document-range o)]))]
      (if from (input/set-caret db {:anchor from :focus to}) db))
    db))

(flow/reg-event ::grow-selection grow-selection)

(defn move-to-document-end
  "The caret goes to the end of the text; with `extend?` the selection grows
  to it from where it was. Original: YXl (HGd)."
  [db vk object-id & [extend?]]
  (let [end (some-> (input/object db vk object-id) input/end-position)
        cur (input/caret db)]
    (cond
      (nil? end) db
      extend? (input/set-caret db {:anchor (if (map? cur) (:anchor cur) (or cur end)) :focus end})
      :else (input/set-caret db end))))

(flow/reg-event ::move-to-document-end move-to-document-end)
