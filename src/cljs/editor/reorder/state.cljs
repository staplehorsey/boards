(ns editor.reorder.state
  "Dragging the blocks of a doc to reorder them: a block's handle starts the
  drag (with the other selected blocks, when the block is one of them), the
  block under the pointer is the target (the drop goes before it or after it,
  by the half of it the pointer is in), and dropping gives the blocks new
  sort keys between those of their new neighbours. Original: editor.reorder.state
  (drag-start, drag-move, drag-drop, drag-end)."
  (:require [editor.core.views.input :as input]
            [uni.core.str-index :as str-index]
            [uni.flow :as flow]))

(defn reordered
  "`content` (a doc's blocks) with the blocks `ids` moved to before or after
  (`after?`) block `target-id`, in their own order; nil when nothing moves.
  The title stays first: nothing goes before it, and it does not move."
  [content ids target-id after?]
  (let [order (mapv key (sort-by (comp str :idx val) content))
        title-id (first order)
        ids (filterv (set ids) order)
        moving (set ids)]
    (when (and (seq ids) (not (moving target-id)) (not (moving title-id)))
      (let [others (filterv (complement moving) order)
            at (count (take-while #(not= % target-id) others))
            i (if (or after? (= target-id title-id)) (inc at) at)
            new-order (vec (concat (take i others) ids (drop i others)))]
        (when (not= order new-order)
          (let [idx-of #(some-> (get content %) :idx)
                prev (idx-of (nth others (dec i)))
                nxt (idx-of (get others i))]
            (loop [ids ids prev prev content content]
              (if-let [id (first ids)]
                (let [k (str-index/key-between prev nxt)]
                  (recur (next ids) k (assoc-in content [id :idx] k)))
                content))))))))

(flow/reg-sub ::drag (fn [db] (::drag db)))

(defn start
  "The drag of blocks `ids` of doc `editor-id` starts."
  [db editor-id ids]
  (assoc db ::drag {:editor-id editor-id :ids (vec ids)}))

(flow/reg-event ::drag-start start)

(defn over
  "The pointer is over block `block-id`: the drop would go before it or after it."
  [db block-id after?]
  (cond-> db
    (and (::drag db) (not= [block-id after?] (get-in db [::drag :target])))
    (assoc-in [::drag :target] [block-id after?])))

(flow/reg-event ::drag-move over)

(defn end [db] (dissoc db ::drag))

(flow/reg-event ::drag-end end)

(defn drop-blocks
  "Drops the dragged blocks at the target, and ends the drag."
  [db vk]
  (let [{:keys [editor-id ids target]} (::drag db)
        db (end db)]
    (if-let [[target-id after?] target]
      (let [o (input/object db vk editor-id)]
        (if-let [content (some-> o (get-in [:data :content]) (reordered ids target-id after?))]
          (-> (input/before-edit db o nil [[(first ids) 0] [(first ids) 0]])
              (input/save-object vk (assoc-in o [:data :content] content))
              ;; The caret goes to the start of the block that was dragged.
              (assoc ::input/caret [(first ids) 0]))
          db))
      db)))

(flow/reg-event ::drag-drop drop-blocks)
