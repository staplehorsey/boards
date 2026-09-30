(ns board.keyboard
  "Board keyboard modes: the shortcuts of :kb-mode/board (entered by every
  board view) and :kb-mode/flowchart-tool (entered by the flowchart toolbar),
  and the board keyboard predicates. Original: the xV methods at main.js:490986
  and 491476, uVg (esc), the kb-pred registry (r8d)."
  (:require [app.keyboard.state :as keyboard]
            [board.connector.state]
            [board.flowchart.tools.state]
            [board.frame.section.state]
            [board.freehand.state]
            [board.icon.state]
            [board.mindmap.state]
            [board.simple-note.state]
            [board.state.access]
            [board.text.object.state]
            [board.tool.state]
            [board.toolbar.add-menu.s]
            [board.toolbar.mode.state]
            [board.viewport.pan.state]
            [items.state.access]
            [task.features]
            [uni.flow :as flow]))

(defmethod keyboard/kb-pred :kb-pred/readwrite [_ {:keys [viewport-key]}]
  (flow/<sub :board.state.access/readwrite? viewport-key))

(defmethod keyboard/kb-pred :kb-pred/comment? [_ {:keys [viewport-key]}]
  (flow/<sub :items.state.access/can-comment? (:file-id viewport-key)))

(defn- exit-current-context
  "Leaves whatever is active, innermost first. Original: uVg."
  [{:keys [viewport-key]} _e]
  ;; TODO(port): object state machines (Rre), the context menu, connector and
  ;; wireframe secondary tools, text inputs, moving objects, the selection,
  ;; active groups, comments and the sidebar come first in the original.
  (cond
    (flow/sub @flow/app-db :board.tool.state/active-pri-tool)
    (do (flow/dispatch :board.tool.state/unselect-tool {:shortcut "esc"}) true)

    (flow/sub @flow/app-db :board.viewport.pan.state/persistent-quick-pan?)
    (do (flow/dispatch :board.viewport.pan.state/end-quick-pan-mode) true)

    :else (do viewport-key false)))

(defn- card-mode
  "Original: the shift-c handler."
  [{:keys [viewport-key]} _e]
  (when-let [mode (cond (flow/sub @flow/app-db :task.features/tasks-in-boards? (:file-id viewport-key)) :tasks
                        (flow/sub @flow/app-db :task.features/notes-in-boards?) :notes)]
    (flow/dispatch :board.toolbar.mode.state/switch-mode mode {:shortcut "shift-c"})
    true))

;; TODO(port): shortcuts whose handlers aren't ported yet: shift-/ (shortcut
;; help), arrows and shift/defmod-arrows (nudge or pan, rTg), i (import image),
;; defmod-z / defmod-shift-z / defmod-y (undo, redo), defmod-alt-m (comment),
;; defmod-shift-g (ungroup), defmod-shift-d (default style), alt-] alt-[
;; defmod-alt-] defmod-alt-[ (z-order, gN), backspace/delete (oVg), enter and
;; defmod-r (edit object), defmod-shift-arrows (resize, sTg), defmod-a (select
;; all), defmod-p (print), shift-ctrl-c (capture frame children), shift-alt-v /
;; shift-alt-h (auto-layout), shift-alt-c (comment badges), c with comment
;; access (comment tool), and the clipboard window events (ASg).
(defmethod keyboard/mode-shortcuts :kb-mode/board [_ _context]
  {:shortcuts
   [{:shortcut "w" :title "Wireframe mode" :when :kb-pred/readwrite
     :handler [:board.toolbar.mode.state/switch-mode :wireframe {:shortcut "w"}]}
    {:shortcut "shift-c" :title "Card mode" :when :kb-pred/readwrite :handler card-mode}
    {:shortcut "q" :title "Diagram mode" :when :kb-pred/readwrite
     :handler [:board.toolbar.mode.state/switch-mode :flowchart {:shortcut "q"}]}
    {:shortcut "c" :title "Select connector tool" :when :kb-pred/readwrite
     :handler [:board.connector.state/select-connector-tool :shortcut "c"]}
    {:shortcut "t" :title "Select text tool" :when :kb-pred/readwrite
     :handler [:board.text.object.state/select-text-tool :shortcut "t"]}
    {:shortcut "n" :title "Select sticky note tool" :when :kb-pred/readwrite
     :handler [:board.simple-note.state/select-simple-note-tool :shortcut "n"]}
    {:shortcut "h" :title "Freehand pen" :when :kb-pred/readwrite
     :handler [:board.freehand.state/select-freehand-tool :freehand/pen {:shortcut "h"}]}
    {:shortcut "shift-h" :title "Freehand marker" :when :kb-pred/readwrite
     :handler [:board.freehand.state/select-freehand-tool :freehand/marker {:shortcut "shift-h"}]}
    {:shortcut "." :title "Select section tool" :when :kb-pred/readwrite
     :handler [:board.frame.section.state/select-section-tool :shortcut "."]}
    {:shortcut "/" :title "Open add menu" :when :kb-pred/readwrite
     :handler [:board.toolbar.add-menu.s/open-add-menu :shortcut "/"]}
    {:shortcut "esc" :title "Exit current context" :handler exit-current-context}]})

;; TODO(port): the other shape types (u pill, o ellipse, d diamond, l divider,
;; b brace, p parallelogram, g triangle, f hexagon, y cylinder, e table, j cloud,
;; v star, a annotation) need their shape tool info (v2f), and x the icon picker.
(defmethod keyboard/mode-shortcuts :kb-mode/flowchart-tool [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   [{:shortcut "s" :title "New shape"
     :handler [:board.flowchart.tools.state/select-shape-tool nil :visible? true :generic? true :shortcut "s"]}
    {:shortcut "r" :title "New rectangle"
     :handler [:board.flowchart.tools.state/select-shape-tool :rect :visible? true :shortcut "r"]}
    {:shortcut "m" :title "New mindmap"
     :handler [:board.mindmap.state/select-mindmap-tool :shortcut "m"]}
    {:shortcut "x" :title "Icon tool" :handler [:board.icon.state/select-icon-tool :shortcut "x"]}]})
