(ns board.text.state
  "Text size of objects. Original: board.object.model's text size
  multimethods (mxb, WI, r_, nxb) and :board.text.state/change-text-size."
  (:require [board.object.model.default-style :as default-style]
            [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [items.state :as items]
            [uni.flow :as flow]))

(defn- object-type [o] (get-in o [:data :object-type]))

(defmulti supported-text-sizes
  "Font sizes offered for an object, smallest first. Original: mxb."
  object-type)

(defmethod supported-text-sizes :default [_] [:xs :s :m :l0 :l1 :l2])
(defmethod supported-text-sizes :text [_] [:xs :s :m :l0 :l1 :l2 :l3 :l4 :l5 :l6 :l7 :l8])

(defmulti font-size
  "Original: WI (default kxb); a card's and a stack's is their size."
  object-type)

(defmethod font-size :default [o] (get-in o [:data :style :font-size] :m))
(defmethod font-size :task [o] (get-in o [:data :size] :m))
(defmethod font-size :stack [o] (get-in o [:data :size] :m))

(defmulti set-font-size
  "Original: r_ (default lxb)."
  (fn [o _] (object-type o)))

(defmethod set-font-size :default [o size] (assoc-in o [:data :style :font-size] size))

(defmethod set-font-size :simple-note [o size]
  (update-in o [:data :style] assoc :font-size size :autosize-text? false))

(defn next-text-size
  "The size one step down (`smaller?`) or up from `current`, clamped.
  Original: nxb."
  [o smaller? current]
  (let [sizes (cond-> (supported-text-sizes o) smaller? reverse)]
    (or (second (drop-while #(not= % current) sizes)) (last sizes))))

(defn change-text-size
  "One size step for each of `ids`. Original: RJg."
  [db ids smaller?]
  (-> (reduce (fn [db id]
                (upd/update-object-f db id (fn [o] (render/render-object (set-font-size o (next-text-size o smaller? (font-size o)))
                                                                         (placeholder/render-context db (:parent-id o))))))
              db ids)
      (undo/reg-checkpoint :operation :undo/set-font-size)))

(flow/reg-event ::change-text-size change-text-size)

(defn set-text-size
  "Size `size` for each of `ids`. Original: QJg."
  [db ids size]
  (-> (reduce (fn [db id]
                (let [board-id (:parent-id (items/get-item db id))
                      ctx (placeholder/render-context db board-id)]
                  (upd/update-object-f db id #(render/render-object (set-font-size % size) ctx))))
              db ids)
      (undo/reg-checkpoint :operation :undo/set-font-size)))

(flow/reg-event ::set-text-size set-text-size)

;; ---------------------------------------------------------------------------
;; Marks on whole objects

(defn text-style-active?
  "Whether every object of `objects` has `mark` (in its marks, or as its
  style attribute when it has no rich text). Original: TJg."
  [objects mark]
  (and (seq objects)
       (every? #(or (contains? (set (get-in % [:data :marks])) mark)
                    (case mark
                      :b (= :bold (get-in % [:data :style :font-weight]))
                      :i (= :italic (get-in % [:data :style :font-style]))
                      false))
               objects)))

(defn set-text-style
  "Marks all the text of objects `ids` with `mark` (or unmarks it).
  Original: UJg (with sGb)."
  [db ids mark on?]
  (-> (reduce (fn [db id]
                (upd/update-object-f db id (fn [o] (render/render-object (default-style/set-text-mark o mark on?)
                                                                         (placeholder/render-context db (:parent-id o))))))
              db ids)
      (undo/reg-checkpoint)))

(flow/reg-event ::set-text-style set-text-style)

;; ---------------------------------------------------------------------------
;; Block types

(defn block-tag
  "The tag all of `object`'s blocks have (:p when mixed). Original: xGb."
  [object]
  (let [tags (set (map (comp #(or % :p) :tag val) (get-in object [:data :content])))]
    (if (= 1 (count tags)) (first tags) :p)))

(defn- set-tag
  "`object` with every block a `tag`. Original: zGb."
  [object tag]
  (-> object
      (update-in [:data :content] #(into {} (map (fn [[id b]] [id (assoc b :tag tag)])) %))
      (assoc-in [:data :only-block-tag] tag)))

(defn set-block-tag
  "Makes every block of objects `ids` a `tag` (:p, :ul, :ol, :checklist);
  the renderer numbers lists and draws checkboxes. Original: VJg."
  [db ids tag]
  (-> (reduce (fn [db id]
                (upd/update-object-f db id (fn [o] (render/render-object (set-tag o tag)
                                                                         (placeholder/render-context db (:parent-id o))))))
              db ids)
      (undo/reg-checkpoint)))

(flow/reg-event ::set-block-tag set-block-tag)

(defn rerender-code-blocks
  "Draws the objects with code blocks again, once the highlighter is loaded.
  Original: highlighter-loaded? (set-highlighter-loaded)."
  [db]
  (reduce (fn [db o]
            (if (and (= :object (:item-type o))
                     (some #(= :code-block (:tag %)) (vals (get-in o [:data :content]))))
              (upd/update-object-f db (:item-id o)
                                   #(render/render-object % (placeholder/render-context db (:parent-id %))))
              db))
          db (items/all-items db)))

(flow/reg-event ::rerender-code-blocks rerender-code-blocks)
