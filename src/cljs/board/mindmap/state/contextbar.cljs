(ns board.mindmap.state.contextbar
  "What the context bar of mind map nodes asks of the board: which of the
  selected nodes have children (their collapse button), and the text the
  icon picker starts searching for. Original: board.mindmap.state.contextbar
  (with-children g0g/gqk, default-icon-search-text m0g/CQk; main.js:313584,
  313609, 491801-491815)."
  (:require [board.object.render :as render]
            [items.state]
            [uni.flow :as flow]))

(flow/reg-sub ::with-children
              ;; The selected nodes that have child nodes. Original: g0g.
              (fn [db ids]
                (vec (filter (fn [id]
                               (when-let [node (items.state/get-item db id)]
                                 (some #(and (= id (get-in % [:data :parent-object-id]))
                                             (not (:deleted %))
                                             (= :mindmap (get-in % [:data :object-type])))
                                       (vals (get-in db [:items (:parent-id node) :woc :items])))))
                             ids))))

(flow/reg-sub ::default-icon-search-text
              ;; The node's text, but not the "Mind map" a new node starts with.
              ;; Original: m0g.
              (fn [db id]
                (when-let [node (items.state/get-item db id)]
                  (let [text (render/text-of node)]
                    (when (not= text "Mind map") text)))))
