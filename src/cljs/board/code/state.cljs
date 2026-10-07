(ns board.code.state
  "The code object: a block of code on the board, 780 wide, in the small
  font, whose text is a code block with its own syntax (set from the bar's
  Syntax Highlighting menu, board.contextbar.views.palette/code-language).
  The Code tool of the shape picker places one with a click and opens it
  for typing. Original: the :code object type (mn: n1, wJ, px, lJ, eL with
  y1f, iM, pO; main.js:479311-479359) and the template of the Code tool
  (i0g, main.js:286043).
  The line numbers (the object's :line-numbers?, u1f and v1f; drawn by
  board.object.render, in the editor by board.editor.views) are switched by
  the bar's Line numbers button, a step of undo of their own. What is pasted
  in is code line by line in one syntax (the plugin hfm, A1f: in
  editor.core.state.clipboard), and the bar's Syntax Highlighting menu sets
  the syntax of all of a selected object's code."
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
  ;; by the text renderer, in their box, which is as wide as the object.
  (let [style (get-in object [:data :style])
        object (-> object
                   (update-in [:data :style :font-size] #(or % :s))
                   (update-in [:data :style :color] #(or % :default))
                   (update :data dissoc :autosize))
        object (cond-> object (nil? (get-in object [:data :rect :width])) (assoc-in [:data :rect :width] 780))]
    ;; Drawn in the small font and the default color, which the object's style does not say.
    (-> (binding [render/*code-box* {:width (get-in object [:data :rect :width])}]
          (render/render-object (assoc-in object [:data :object-type] :text) ctx))
        (assoc-in [:data :object-type] :code)
        (assoc-in [:data :style] style))))

;; ---------------------------------------------------------------------------
;; What the bar changes

(defn line-numbers?
  "Whether the code object shows line numbers. Original: u1f."
  [object]
  (= true (get-in object [:data :line-numbers?])))

(defn with-line-numbers
  "`object` with line numbers on or off (the key goes when off). Original: v1f."
  [object on?]
  (if on?
    (assoc-in object [:data :line-numbers?] true)
    (update object :data dissoc :line-numbers?)))

(defn syntax
  "The syntax all the code blocks of `object` have, :auto when they differ (or it has none)."
  [object]
  (let [syntaxes (set (keep #(when (= :code-block (:tag %)) (:syntax % :auto)) (vals (get-in object [:data :content]))))]
    (if (= 1 (count syntaxes)) (first syntaxes) :auto)))

(defn with-syntax
  "`object` with all its code blocks of syntax `s`. Original: the syntax menu with the object selected
  (bHd on all the object's blocks)."
  [object s]
  (update-in object [:data :content]
             (fn [content] (update-vals content #(cond-> % (= :code-block (:tag %)) (assoc :syntax s))))))

(defn code-object?
  "Whether `object` is a code object."
  [object]
  (= :code (get-in object [:data :object-type])))
