(ns board.contextbar.views
  "The context bar: style controls above the selection. It shows 100ms after
  the selection settles and hides while the pointer is busy (dragging).
  Original: f0h / e0h / c0h (main.js:342668-342718)."
  (:require [board.connector.state.move-anchor]
            [board.wireframe.divider.endpoint]
            [board.contextbar.state :as state]
            [board.contextbar.views.palette :as palette]
            [board.table.contextbar]
            [board.wireframe.element.contextbar]
            [board.object.state.moving]
            [board.pointer.state.busy]
            [board.resize.state]
            [board.selection.state]
            [board.editor.state]
            [editor.contextbar.state]
            [editor.link.plugin.insert-link.state]
            [editor.spelling.hover-menu.state]
            [reagent.core :as r]
            [uni.core :refer [css cx]]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private contextbar-class (str (gensym "contextbar")))
;; Original: ZEd. Clicks inside keep the text editor focused.
(def preserve-editor-focus-class (str (gensym "preserve-editor-focus")))

(defn- contextbar*
  "Original: c0h."
  [vk ids hidden?]
  [:div {:class (cx [contextbar-class preserve-editor-focus-class]
                    (css :position :absolute :top 0 :left 0 :overflow :visible :transition "visibility,opacity .1s ease-in-out")
                    (if hidden? (css :opacity 0) (css :opacity 1))
                    (if hidden? (css :visibility :hidden) (css :visibility :visible))
                    (css :z-index 799))}
   ;; A different context is a new bar.
   (let [context (<sub ::state/contextbar-context ids vk)]
     (with-meta (palette/options* context ids vk) {:key (str context)}))])

;; The bar is not shown while an editor that draws a bar of its own has it up
;; (:editor.contextbar.state/contextbar?, a doc's selection bar), unless the
;; editor is a board object's, whose bar this is.
(defn- delayed-contextbar
  "Shows the bar for `ids` once they have been selected for 100ms.
  Original: e0h."
  [vk ids]
  (r/with-let [shown-ids (r/atom nil)
               timer (atom nil)
               hidden? (r/atom true)]
    (when-not (or (and (<sub :editor.contextbar.state/contextbar?) (not (<sub :board.editor.state/board-contextbar?)))
                  (<sub :board.pointer.state.busy/pointer-busy?)
                  (<sub :board.object.state.moving/moving-objects?)
                  (<sub :board.object.state.moving/keyboard-moving?)
                  (<sub :board.resize.state/resizing? vk)
                  ;; (Dragging a connector end hides the bar too.)
                  (<sub :board.connector.state.move-anchor/moving-anchor)
                  (<sub :board.wireframe.divider.endpoint/moving)
                  (<sub :editor.link.plugin.insert-link.state/override-contextbar?)
                  (<sub :editor.spelling.hover-menu.state/override-contextbar?))
      (if (not= ids @shown-ids)
        (do (some-> @timer js/clearTimeout)
            (reset! hidden? true)
            (reset! timer (js/setTimeout (fn []
                                           (reset! timer nil)
                                           (reset! shown-ids ids)
                                           (js/requestAnimationFrame #(reset! hidden? false)))
                                         100))
            nil)
        ^{:key (str ids)} [contextbar* vk ids @hidden?]))
    (finally (some-> @timer js/clearTimeout))))

(defn contextbar
  "Original: f0h."
  [vk]
  (r/with-let [_ nil]
    ;; Not for an undone creation, which stays selected but is gone (board.undo.state/undo).
    (when-let [ids (when (seq (<sub :board.selection.state/selected-objects vk))
                     (not-empty (<sub :board.selection.state/selected-object-ids vk)))]
      [delayed-contextbar vk ids])
    (finally (flow/dispatch ::state/set-force-suboptions? false))))
