(ns board.code.state
  "The code object: a block of code on the board, 780 wide, in the small
  font, whose text is a code block with its own syntax (set from the bar's
  Syntax Highlighting menu, board.contextbar.views.palette/code-language).
  The Code tool of the shape picker places one with a click and opens it
  for typing. Original: the :code object type (mn: n1, wJ, px, lJ, eL with
  y1f, iM, pO; main.js:479311-479359) and the template of the Code tool
  (i0g, main.js:286043).
  TODO(port): the line numbers (u1f, v1f, the editor's line-numbers class),
  the plugin that gives pasted code lines one syntax (hfm: A1f) and the
  code object's own undo of syntax changes."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.resize.state :as resize]
            [board.text.state :as text]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [uni.core.str-index :as str-index]))

(defmethod tool/pri-tool :code-add [k]
  {:key k :type :code :icon :text-code-20 :tooltip "Code" :cursor add/crosshair-cursor
   :no-object-select? true})

(defn- code-content
  "One empty code block. Original: the content of i0g's template."
  []
  {(random-uuid) {:tag :code-block :idx (str-index/key-between nil nil) :indent 0 :syntax :auto :content []}})

(defmethod add/new-object-data :code [_ _]
  {:object-type :code
   :content (add/template-block :code code-content)
   :style {:font-size :s}
   :rect {:width 780 :height 36}
   :v 91 :hitboxes nil :ref-item-deps nil})

;; Placed with a click, opened for typing.
(defmethod add-views/edit-on-add? :code [_] true)
(defmethod tool-views/tool-mouse-move :code [db _ vk info] (add-views/update-placeholder-pos db vk info))
(defmethod tool-views/tool-mouse-leave :code [db _ _ _] (add-views/preadd-leave-canvas db))
(defmethod tool-views/tool-mouse-down :code [_ vk e] (add-views/start-placement! vk e))

;; Its width is its own: the text wraps in it, and its height follows the
;; text. The font sizes are the small ones (px, oL, pL).
(defmethod text/supported-text-sizes :code [_] [:xs :s :m :l0])
(defmethod resize/min-size :code [_] {:width 100 :height 36})

(defmethod render/render-object :code [object ctx]
  ;; A text of fixed width whose text is code (y1f): the code blocks are drawn
  ;; by the text renderer, in their box.
  (let [object (-> object
                   (update-in [:data :style :font-size] #(or % :s))
                   (update-in [:data :style :color] #(or % :default))
                   (update :data dissoc :autosize))
        object (cond-> object (nil? (get-in object [:data :rect :width])) (assoc-in [:data :rect :width] 780))]
    (-> (render/render-object (assoc-in object [:data :object-type] :text) ctx)
        (assoc-in [:data :object-type] :code))))
