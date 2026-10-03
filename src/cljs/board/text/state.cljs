(ns board.text.state
  "Text size of objects. Original: board.object.model's text size
  multimethods (mxb, WI, r_, nxb) and :board.text.state/change-text-size."
  (:require [board.object.render :as render]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.undo.state :as undo]
            [uni.flow :as flow]))

(defn- object-type [o] (get-in o [:data :object-type]))

(defmulti supported-text-sizes
  "Font sizes offered for an object, smallest first. Original: mxb."
  object-type)

(defmethod supported-text-sizes :default [_] [:xs :s :m :l0 :l1 :l2])
(defmethod supported-text-sizes :text [_] [:xs :s :m :l0 :l1 :l2 :l3 :l4 :l5 :l6 :l7 :l8])

(defn font-size
  "Original: WI (default kxb)."
  [o]
  (get-in o [:data :style :font-size] :m))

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
                (upd/update-object-f db id (fn [o] (set-font-size o (next-text-size o smaller? (font-size o))))))
              db ids)
      (undo/reg-checkpoint :operation :undo/set-font-size)))

(flow/reg-event ::change-text-size change-text-size)

;; ---------------------------------------------------------------------------
;; Marks on whole objects

(defn- unwrap
  "`nodes` without `mark` anywhere."
  [nodes mark]
  (mapcat (fn [n] (cond (string? n) [n]
                        (= mark (first n)) (unwrap (rest n) mark)
                        :else [(into [(first n)] (unwrap (rest n) mark))]))
          nodes))

(defn- set-mark
  "`object` with all its text marked `mark` (or, with `on?` false, not).
  Original: qGb (all of the text) for objects with rich text."
  [object mark on?]
  (-> object
      (update-in [:data :content]
                 (fn [content]
                   (into {} (map (fn [[id block]]
                                   (let [plain (vec (unwrap (:content block) mark))]
                                     [id (assoc block :content (if (and on? (some #(or (not (string? %)) (seq %)) plain))
                                                                 [(into [mark] plain)]
                                                                 plain))])))
                         content)))
      (update-in [:data :marks] #(if on? (conj (set %) mark) (disj (set %) mark)))))

(defn text-style-active?
  "Whether every object of `objects` has `mark`. Original: TJg."
  [objects mark]
  (and (seq objects) (every? #(contains? (set (get-in % [:data :marks])) mark) objects)))

(defn set-text-style
  "Marks all the text of objects `ids` with `mark` (or unmarks it).
  Original: UJg.
  TODO(port): objects without rich text keep the mark in their style (sGb)."
  [db ids mark on?]
  (-> (reduce (fn [db id]
                (upd/update-object-f db id (fn [o] (render/render-object (set-mark o mark on?)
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
  "Makes every block of objects `ids` a `tag` (:p, :ul …). Original: VJg.
  TODO(port): numbered lists and checklists (their numbers and boxes)."
  [db ids tag]
  (-> (reduce (fn [db id]
                (upd/update-object-f db id (fn [o] (render/render-object (set-tag o tag)
                                                                         (placeholder/render-context db (:parent-id o))))))
              db ids)
      (undo/reg-checkpoint)))

(flow/reg-event ::set-block-tag set-block-tag)
