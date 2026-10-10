(ns editor.reorder.views
  "What a doc shows while its blocks are dragged: the dragged blocks dimmed and
  a line where the drop would go, and the drag handlers of the doc's content."
  (:require [editor.reorder.state :as state]
            [editor.selection.dom :as selection-dom]
            [uni.flow :as flow :refer [<sub]]))

(defn styles
  "The style element for the drag, over the content class `content-cls`."
  [content-cls]
  (when-let [{:keys [ids target]} (<sub ::state/drag)]
    [:style
     (str (apply str (for [id ids] (str "." content-cls " [data-block-id=\"" id "\"]{opacity:.4}")))
          (when-let [[id after?] target]
            (str "." content-cls " [data-block-id=\"" id "\"]{box-shadow:0 "
                 (if after? "2px" "-2px") " 0 0 0 rgb(35,134,222)}")))]))

(defn target-at
  "[block-id after?] for the block of `content` the pointer at height `y` is
  at: the block it is in (after it when in its lower half), else the nearest."
  [^js content y]
  (let [els (array-seq (.querySelectorAll content "[data-block-id]"))
        mid #(let [r (.getBoundingClientRect %)] (+ (.-top r) (/ (.-height r) 2)))]
    (when (seq els)
      (let [el (or (first (filter #(let [r (.getBoundingClientRect %)] (<= (.-top r) y (.-bottom r))) els))
                   ;; (Between two blocks: the nearer one.)
                   (apply min-key #(let [r (.getBoundingClientRect %)] (min (js/Math.abs (- y (.-top r))) (js/Math.abs (- y (.-bottom r)))))
                          els))]
        [(uuid (.getAttribute el "data-block-id")) (> y (mid el))]))))

(defn handlers
  "The drag handlers of the content element `content-ref` (a ref) of a doc,
  `vk` its viewport key."
  [vk content-ref]
  {:on-drag-over (fn [^js e]
                   (when-let [{:keys [target]} (flow/sub @flow/app-db ::state/drag)]
                     (.preventDefault e)
                     (when-let [at (some-> (.-current content-ref) (target-at (.-clientY e)))]
                       (when (not= at target) (flow/dispatch ::state/drag-move (first at) (second at))))))
   :on-drop (fn [^js e]
              (when (flow/sub @flow/app-db ::state/drag)
                (.preventDefault e)
                (flow/dispatch-sync ::state/drag-drop vk)
                ;; (At once, while the blocks moved are still to be drawn: the caret is put at the
                ;; start of the first one as they are.)
                (when-let [place! (:place-caret! @selection-dom/current)] (place!))))})
