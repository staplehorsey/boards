(ns editor.selection.move
  "Moving and growing the editor's selection with the keyboard. The editor
  moves its own selection (left and right by character or word, up, down,
  Home and End by line, collapsing or extending it) and puts it back in the
  DOM; the page keys are the browser's. Original: editor.selection.move
  (keyboard-move kS, grow-selection g$).
  In a block of right-to-left text the keys go by what is seen: the left key
  moves forward in the text, the right key backward (the orientation the
  original measures of the focus, :measured-orientation of the dims). A
  block of both directions is left to the browser's moves."
  (:require [editor.core.model.nodes :as nodes]
            [editor.core.views.input :as input]
            [editor.selection.state]
            [uni.flow :as flow]))

(def ^:private rtl-re (js/RegExp. "[\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFF]"))

(def ^:private ltr-re (js/RegExp. "[A-Za-z\\u00C0-\\u058F\\u0900-\\uFB1C]"))

(defn text-orientation
  "How `text` reads: :rtl when all its letters are of right-to-left scripts,
  :ltr when none are, :mixed else."
  [text]
  (let [rtl? (boolean (re-find rtl-re text))
        ltr? (boolean (re-find ltr-re text))]
    (cond (and rtl? ltr?) :mixed rtl? :rtl :else :ltr)))

(defn orientation
  "How the text of block `block-id` of `o` reads."
  [o block-id]
  (text-orientation (nodes/text (input/block-content o block-id))))

(defn own-move?
  "Whether the editor moves the selection itself for a key: left or right
  by character or word, in text that reads in one direction."
  [o direction unit anchor focus]
  (and (#{:backward :forward} direction)
       (#{:character :word} unit)
       (not-any? (fn [[id _]] (= :mixed (orientation o id))) [anchor focus])))

(defn- seen-direction
  "`direction` (the key's: :backward is left) as the text moves at `focus`."
  [o direction [id _]]
  (if (= :rtl (orientation o id))
    ({:backward :forward :forward :backward} direction)
    direction))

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
            direction (seen-direction o direction focus)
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

(defn collapse-selection
  "The selection of editor `editor-id` is a caret at board point `pos` (where
  the pointer pressed). Original: Swl."
  [db editor-id pos]
  (assoc-in db [:editor.selection.state/editors editor-id :caret-at] pos))

(flow/reg-event ::collapse-selection collapse-selection)

(defn set-orientation-from-point
  "How the text the caret was put in reads, :ltr, :rtl or :mixed. Original: Ajl."
  [db editor-id text]
  (assoc-in db [:editor.selection.state/editors editor-id :orientation] (text-orientation (or text ""))))

(flow/reg-event ::set-orientation-from-point set-orientation-from-point)
