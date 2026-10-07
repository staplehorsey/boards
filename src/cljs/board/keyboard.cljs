(ns board.keyboard
  "Board keyboard modes: the shortcuts of :kb-mode/board (entered by every
  board view) and :kb-mode/flowchart-tool (entered by the flowchart toolbar),
  and the board keyboard predicates. Original: the xV methods at main.js:490986
  and 491476, uVg (esc), the kb-pred registry (r8d)."
  (:require [app.keyboard.state :as keyboard]
            [app.keyboard.views.help]
            [board.table.clipboard]
            [clojure.string :as str]
            [board.table.select]
            [common.table.editor.state]
            [common.table.state.ops]
            [editor.core.state.hover]
            [common.table.comment.state]
            [common.table.selection.state]
            [board.wireframe.icon.state]
            [board.connector.state]
            [board.connector.state.add]
            [board.connector.state.move-anchor]
            [board.layout.state]
            [board.table.edit]
            [board.wireframe.element.model]
            [board.wireframe.element.state]
            [board.group.object.state]
            [board.link.state]
            [board.plan.stack.state]
            [board.plan.task.state]
            [board.compound.selection]
            [board.sequence-diagram.compound.state]
            [board.sequence-diagram.diagram :as diagram]
            [items.state :as items-state]
            [board.text.state]
            [board.group.state.upd]
            [board.grid.state]
            [board.image.crop.state :as crop]
            [board.image.crop.editing :as crop-editing]
            [board.image.state]
            [board.input.state]
            [board.object.state.align]
            [app.api]
            [red.clipboard]
            [board.clipboard.image]
            [board.print.state]
            [board.share.copy-as]
            [search.state.combined-menu]
            [board.object.state.lock]
            [board.object.model :as object-model]
            [board.object.state.add :as object-add]
            [board.object.state.create]
            [board.quickadd.state :as quickadd]
            [board.object.state.move]
            [board.object.state.moving]
            [board.selection.state]
            [board.undo.state]
            [board.viewport.state]
            [board.flowchart.tools.state]
            [board.frame.model]
            [board.frame.section.state]
            [board.frame.state]
            [board.wireframe.frame.state]
            [board.freehand.state]
            [board.icon.state]
            [board.mindmap.state]
            [board.mindmap.state.move]
            [board.mindmap.views.interactions]
            [board.plan.note.state]
            [board.simple-note.state :as simple-note]
            [board.clipboard.state]
            [board.clipboard.paste]
            [board.comment.state]
            [file.sidebar.state]
            [common.clipboard.state]
            [board.resize.state]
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

(defn- input-active? [] (flow/sub @flow/app-db :board.input.state/input-active?))

(defn- exit-current-context
  "Leaves whatever is active, innermost first. Original: uVg."
  [{:keys [viewport-key]} _e]
  ;; In the original's order: the pointer state machine takes Escape first (Rre: the
  ;; canvas surface's, board.canvas.pointer.views), then an open context menu closes
  ;; itself (app.context-menu.views, before other shortcuts see the key); the
  ;; secondary tools of a connector (add-connector) and of dividers and annotations
  ;; (w-divider-add, w-annotation-add, placed as primary tools here) end with their
  ;; tool; text inputs, moving objects (the move handles Escape itself), the selection,
  ;; the entered group, an open comment (the comment lane's) and the sidebar follow.
  (cond
    (flow/sub @flow/app-db :board.connector.state.add/root)
    (do (board.connector.state.add/cancel! viewport-key) true)

    (flow/sub @flow/app-db :board.tool.state/active-pri-tool)
    (do (flow/dispatch :board.tool.state/unselect-tool {:shortcut "esc"}) true)

    (flow/sub @flow/app-db :board.viewport.pan.state/persistent-quick-pan?)
    (do (flow/dispatch :board.viewport.pan.state/end-quick-pan-mode) true)

    ;; An open comment closes (deselect-comment, Ywd).
    (flow/sub @flow/app-db :board.comment.state/open)
    (do (flow/dispatch :board.comment.state/close) true)

    ;; A table's cell in input mode leaves it (the table editor plugin's esc).
    (let [id (flow/sub @flow/app-db :board.input.state/input-object-id)]
      (and id (= :fresh-table (get-in (items-state/get-item @flow/app-db id) [:data :object-type]))))
    (do (flow/dispatch :common.table.editor.state/exit-input-mode (flow/sub @flow/app-db :board.input.state/input-object-id))
        true)

    (input-active?)
    (do (flow/dispatch :board.input.state/unset-input-object-id) true)

    ;; Objects being moved: the move ends itself on Escape (not handled here).
    (flow/sub @flow/app-db :board.object.state.moving/moving-objects?)
    false

    ;; Selected cells of a table: Escape goes back to the table (the table
    ;; editor plugin's esc, select-table).
    (flow/sub @flow/app-db :board.table.select/active? viewport-key)
    (do (flow/dispatch :editor.core.state.hover/set-hover-block-id nil)
        (flow/dispatch :common.table.selection.state/select-table
                       (first (flow/sub @flow/app-db :board.selection.state/selected-object-ids viewport-key)))
        true)

    (flow/sub @flow/app-db :board.selection.state/anything-selected? viewport-key)
    (do (flow/dispatch :board.selection.state/unselect-objects viewport-key) true)

    (flow/sub @flow/app-db :board.group.object.state/active-group-id viewport-key)
    (do (flow/dispatch :board.selection.state/select-active-group viewport-key) true)

    ;; The open sidebar closes (Y5).
    (flow/sub @flow/app-db :file.sidebar.state/sidebar)
    (do (flow/dispatch :file.sidebar.state/close-sidebar) true)

    :else (do viewport-key false)))

(defn- card-mode
  "Original: the shift-c handler."
  [{:keys [viewport-key]} _e]
  (when-let [mode (cond (flow/sub @flow/app-db :task.features/tasks-in-boards? (:file-id viewport-key)) :tasks
                        (flow/sub @flow/app-db :task.features/notes-in-boards?) :notes)]
    (flow/dispatch :board.toolbar.mode.state/switch-mode mode {:shortcut "shift-c"})
    true))

(flow/reg-event ::capture-frame-children
                ;; The selected frames take the objects that lie in them and drop
                ;; those that don't. Original: the shift-ctrl-c handler's X9e.
                (fn [db vk]
                  (reduce (fn [db o]
                            (if (= :frame (get-in o [:data :object-type]))
                              (object-add/sync-children db (get-in db [:items (:parent-id o) :woc :items (:item-id o)])
                                                        :resizing? true)
                              db))
                          db (flow/sub db :board.selection.state/selected-objects vk))))

(defn- align
  "The alignment shortcuts (the Align commands'): two or more objects align
  to each other, one in a parent within it. Original: I5 through the
  commands of cSg and its siblings."
  [how]
  (fn [{:keys [viewport-key]} _e]
    (let [db @flow/app-db
          objects (flow/sub db :board.selection.state/selected-objects viewport-key)]
      (when (and (not (input-active?))
                 (or (< 1 (count objects))
                     (and (= 1 (count objects)) (get-in (first objects) [:data :parent-object-id]))))
        (flow/dispatch-sync :board.object.state.align/align-selected-objects viewport-key how)
        true))))

(defonce ^:private nudge-timer (atom nil))

(defn- nudge
  "Moves the selection one step, or pans when nothing movable is selected.
  A selected connector anchor moves on its own (p0c). Original: rTg/pTg."
  [dir step-kind]
  (fn [{:keys [viewport-key]} _e]
    ;; A single mind map node takes the plain arrows (kb-mode/mindmap's
    ;; move-to-side, more specific than this mode's binding).
    (when-not (or (input-active?)
                  (and (= :grid step-kind)
                       (let [os (flow/sub @flow/app-db :board.selection.state/selected-objects viewport-key)]
                         (and (= 1 (count os)) (= :mindmap (get-in (first os) [:data :object-type]))))))
      (let [db @flow/app-db
            vk viewport-key
            step (case step-kind
                   :grid (flow/sub db :board.grid.state/grid-size vk)
                   :large (flow/sub db :board.grid.state/large-nudge-size vk)
                   :pixel 1)
            [axis sign] (case dir :up [:y -1] :down [:y 1] :left [:x -1] :right [:x 1])
            objects (flow/sub db :board.selection.state/selected-objects vk)
            ids (map :item-id (remove #(get-in % [:data :locked]) objects))
            anchor (flow/sub db :board.selection.state/selected-connector-anchor vk)]
        (cond
          (and (flow/sub db :board.state.access/readwrite? vk) anchor (seq objects))
          (do (flow/dispatch :board.connector.state.move-anchor/update-connector-segment vk
                             (:item-id (first objects)) (:segment anchor) {:delta {axis (* sign step)}} :quiet)
              (flow/dispatch :board.undo.state/reg-checkpoint :operation :undo/move-anchor :quiet))
          (and (flow/sub db :board.state.access/readwrite? vk) (seq ids))
          (do (flow/dispatch-sync :board.object.state.moving/set-moving-object-ids ids)
              (flow/dispatch-sync :board.object.state.move/will-move-objects vk ids)
              (flow/dispatch-sync :board.object.state.move/move-moving-objects
                                  {:viewport-key vk :delta {axis (* sign step)}} :quiet)
              (flow/dispatch :board.object.state.move/finish-move-objects vk)
              (flow/dispatch :board.undo.state/reg-checkpoint :operation :undo/move :quiet)
              ;; One unset for a run of nudges (each restarts the wait).
              (some-> @nudge-timer js/clearTimeout)
              (reset! nudge-timer (js/setTimeout #(flow/dispatch :board.object.state.moving/unset-moving-object-ids ids) 200)))

          :else
          (flow/dispatch-sync :board.viewport.state/update-offset vk {axis (* sign 10 step) (if (= :x axis) :y :x) 0} :quiet))
        true))))

(defn- delete-selection
  "Original: oVg. A selected connector anchor goes on its own (S0d)."
  [{:keys [viewport-key]} _e]
  (let [ids (flow/sub @flow/app-db :board.selection.state/selected-object-ids viewport-key)
        objects (flow/sub @flow/app-db :board.selection.state/selected-objects viewport-key)
        anchor (flow/sub @flow/app-db :board.selection.state/selected-connector-anchor viewport-key)]
    (cond
      (and (seq ids) anchor)
      (do (flow/dispatch :board.selection.state/unselect-connector-anchor viewport-key)
          (flow/dispatch :board.connector.state/remove-connector-segment (first ids) (:segment anchor))
          (flow/dispatch :board.undo.state/reg-checkpoint :selected-object-ids ids :operation :undo/delete)
          true)
      ;; A single mind map node: kb-mode/mindmap's delete (Y0g).
      (and (= 1 (count objects)) (= :mindmap (get-in (first objects) [:data :object-type])))
      (do (flow/dispatch :board.mindmap.views.interactions/delete-node viewport-key (:item-id (first objects)))
          true)
      (seq ids)
      (do
      (flow/dispatch :board.selection.state/delete-selected-objects viewport-key)
      (flow/dispatch :board.undo.state/reg-checkpoint :selected-object-ids ids :operation :undo/delete)
      true))))

(defn- toggle-mark
  "Marks (or unmarks) all the text of the selected text objects. Original:
  the format buttons' keybind (hKg) with set-text-style (UJg)."
  [mark]
  (fn [{:keys [viewport-key]} _e]
    (when-not (input-active?)
      (let [objects (flow/sub @flow/app-db :board.selection.state/selected-objects viewport-key)]
        (when (and (seq objects) (every? object-model/supports-text? objects))
          (flow/dispatch :board.text.state/set-text-style (map :item-id objects) mark
                         (not (board.text.state/text-style-active? objects mark)))
          true)))))

(defn- select-all [{:keys [viewport-key]} _e]
  (when-not (input-active?)
    (flow/dispatch :board.selection.state/select-all viewport-key)
    true))

(defmulti on-enter-object
  "Enter on the single selected object. Original: qVg
  (board.views.keyboard/on-enter-object).
  The methods below handle groups and tables."
  (fn [object _vk] (get-in object [:data :object-type])))

;; Enter on a group enters it.
(defmethod on-enter-object :group [object vk]
  (when-not (get-in object [:data :locked])
    (flow/dispatch :board.selection.state/unselect-objects vk)
    (flow/dispatch :board.group.object.state/set-active-group-id vk (:item-id object))
    true))

;; Enter on a table edits a cell.
(defmethod on-enter-object :fresh-table [object vk]
  (flow/dispatch-sync :board.table.edit/edit-first-cell vk (:item-id object))
  true)

(defmethod on-enter-object :default [object vk]
  ;; Original: pVg.
  (when (object-model/supports-text? object)
    (flow/dispatch :board.viewport.state/scroll-object-into-view vk object :text-rect? true)
    (flow/dispatch-sync :board.input.state/set-input-object-id (:item-id object) vk :autoselect :all :force? true)
    true))

(defn- edit-object
  "Original: rVg."
  [{:keys [viewport-key]} _e]
  (when-let [object (flow/sub @flow/app-db :board.selection.state/single-selected-object viewport-key)]
    (on-enter-object object viewport-key)))

(defn- resize
  "Grows or shrinks the selection by a grid step; the objects travel with
  the event, so presses before it runs resize from the same size.
  Original: sTg."
  [axis sign]
  (fn [{:keys [viewport-key]} _e]
    (let [db @flow/app-db
          objects (seq (flow/sub db :board.selection.state/selected-objects viewport-key))]
      (when (and objects (not (input-active?)))
        (flow/dispatch :board.resize.state/resize-objects-inplace
                       {:axis axis :delta (* sign (flow/sub db :board.grid.state/grid-size viewport-key))
                        :objects (vec objects)})))))

(defn- duplicate
  "Original: the defmod-d binding (ymf). A single mind map node takes it
  (kb-mode/mindmap's duplicate-selected-node, the more specific binding)."
  [{:keys [viewport-key]} _e]
  (let [os (flow/sub @flow/app-db :board.selection.state/selected-objects viewport-key)]
    (when-not (and (= 1 (count os)) (= :mindmap (get-in (first os) [:data :object-type])))
      (flow/dispatch :board.clipboard.state/duplicate-selected-objects viewport-key)
      true)))

(defn- copy!
  "Puts the selection on the clipboard. Original: rGg."
  [vk ^js e]
  (if-let [{:keys [html text]} (board.table.clipboard/payload @flow/app-db vk)]
    ;; Selected cells of a table copy as their text and the table's columns.
    (do (.setData (.-clipboardData e) "text/html" html)
        (.setData (.-clipboardData e) "text/plain" text)
        (.preventDefault e)
        true)
    (when-let [{:keys [objects html text file-id image-id]} (board.clipboard.state/copy-payload @flow/app-db vk)]
      (flow/dispatch :board.clipboard.state/presign-imager-request file-id objects image-id)
      (flow/dispatch :board.clipboard.state/save-copied-objects objects)
      (.setData (.-clipboardData e) "text/html" (board.clipboard.image/with-image html image-id))
      (when text (.setData (.-clipboardData e) "text/plain" text))
      (.preventDefault e)
      true)))

(defn- editable? [^js el]
  (and el (or (#{"INPUT" "TEXTAREA"} (.-tagName el)) (.-isContentEditable el))))

(defn- paste!
  "Pastes the clipboard (board objects, or text) on the board. Original: the
  paste window event (through common.clipboard.state/handle-paste).
  Pasted files (images) are added to the board, and other apps' content
  (Miro, FigJam, Lucidchart, Excalidraw) is converted by board.clipboard.apps."
  [vk ^js e]
  (when-not (editable? js/document.activeElement)
    (.preventDefault e)
    (flow/dispatch :common.clipboard.state/handle-paste vk
                   {:html (.getData (.-clipboardData e) "text/html") :text (.getData (.-clipboardData e) "text/plain")
                    :files (vec (array-seq (.-files (.-clipboardData e))))})
    true))

(defn- write-clipboard!
  "Puts `html` (and `text`) on the system clipboard. Original: gLd."
  [html text]
  (when-let [cb (.-clipboard js/navigator)]
    (if (exists? js/ClipboardItem)
      (let [blob (fn [type s] (js/Blob. #js [s] #js {:type type}))
            items (cond-> {"text/html" (blob "text/html" html)} text (assoc "text/plain" (blob "text/plain" text)))]
        (.write cb #js [(js/ClipboardItem. (clj->js items))]))
      (when text (.writeText cb text)))))

(defn- copy-with-clipboard!
  "Copies the selection through the clipboard API, for the iPad client whose copy
  events don't fire for key presses. Original: sGg."
  [vk]
  (when-let [{:keys [objects html text file-id image-id]} (board.clipboard.state/copy-payload @flow/app-db vk)]
    (flow/dispatch :board.clipboard.state/presign-imager-request file-id objects image-id)
    (flow/dispatch :board.clipboard.state/save-copied-objects objects)
    (write-clipboard! (board.clipboard.image/with-image html image-id) text)
    true))

(defn- paste-with-clipboard!
  "Pastes what the clipboard API reads. Original: zGg."
  [vk]
  (when-not (input-active?)
    (some-> (red.clipboard/read-content)
            (.then #(when % (flow/dispatch :common.clipboard.state/handle-paste vk %))))
    true))

(defn- clipboard-shortcuts
  "Copy, cut and paste are the window's events, but on the iPad client they are key
  presses (defmod-c, -x and -v) that use the clipboard API. Original: ASg."
  []
  [{:shortcut "defmod-x" :title "Cut selection to clipboard" :when [:and :kb-pred/ipad :kb-pred/readwrite]
    :handler (fn [{:keys [viewport-key] :as ctx} e]
               (when (and (not (input-active?)) (seq (flow/sub @flow/app-db :board.selection.state/selected-objects viewport-key))
                          (copy-with-clipboard! viewport-key))
                 (delete-selection ctx e)))}
   {:shortcut "defmod-v" :title "Paste from clipboard" :when [:and :kb-pred/ipad :kb-pred/readwrite]
    :handler (fn [{:keys [viewport-key]} _] (paste-with-clipboard! viewport-key))}
   {:shortcut "defmod-c" :title "Copy to clipboard" :when :kb-pred/ipad
    :handler (fn [{:keys [viewport-key]} _] (copy-with-clipboard! viewport-key))}
   {:shortcut "copy" :type :window-event :title "Copy to clipboard" :when [:not :kb-pred/ipad]
    :handler (fn [{:keys [viewport-key]} e] (copy! viewport-key e))}
   {:shortcut "cut" :type :window-event :title "Cut selection to clipboard" :when [:and [:not :kb-pred/ipad] :kb-pred/readwrite]
    :handler (fn [{:keys [viewport-key] :as ctx} e]
               (let [cells? (some? (board.table.clipboard/selected-cells @flow/app-db viewport-key))]
                 (when (copy! viewport-key e)
                   (if cells?
                     (flow/dispatch :common.table.state.ops/clear-selected-cells viewport-key)
                     (delete-selection ctx e)))))}
   {:shortcut "paste" :type :window-event :title "Paste from clipboard" :when [:and [:not :kb-pred/ipad] :kb-pred/readwrite]
    :handler (fn [{:keys [viewport-key]} e] (paste! viewport-key e))}
   {:shortcut "defmod-alt-v" :title "Paste style" :when :kb-pred/readwrite
    :handler (fn [{:keys [viewport-key]} _] (flow/dispatch :board.clipboard.state/paste-style viewport-key) true)}
   {:shortcut "defmod-alt-c" :title "Copy style" :when :kb-pred/readwrite
    :handler (fn [_ _] (js/document.execCommand "copy") true)}])

(defn- save-default-style
  "Original: the defmod-shift-d binding (Q0d)."
  [{:keys [viewport-key]} _e]
  (flow/dispatch :board.object.state.create/save-default-style-for-selected-objects viewport-key)
  true)

(defn- auto-layout
  "Original: the shift-alt-v / shift-alt-h handlers (c6e)."
  [direction]
  (fn [{:keys [viewport-key]} _]
    (flow/dispatch :board.layout.state/layout-selected-objects viewport-key direction)
    true))

(defn- reorder [direction]
  (fn [{:keys [viewport-key]} _e]
    (flow/dispatch :board.selection.state/reorder-selected-objects viewport-key direction)
    true))

(defn- zoom-shortcuts
  "Zooming in, out, to 100%, to the content or selection, and to the levels
  on 3-9; `modal?` ones keep working while a modal mode is on. Original: uTg."
  [& [modal?]]
  (let [on (fn [event & args]
             (fn [{:keys [viewport-key]} _] (apply flow/dispatch event viewport-key args) true))
        level (fn [n] (/ (js/Math.round (* 100 (/ 10 n))) 100))]
    (map #(cond-> % modal? (assoc :modal? true))
         (into
          [{:shortcut "=" :title "Zoom in" :handler (on :board.viewport.state/zoom-in)}
           {:shortcut "+" :title "Zoom in" :handler (on :board.viewport.state/zoom-in)}
           {:shortcut "-" :title "Zoom out" :handler (on :board.viewport.state/zoom-out)}
           {:shortcut "0" :title "Reset zoom" :handler (on :board.selection.state/reset-zoom)}
           {:shortcut "defmod-=" :title "Zoom in" :handler (on :board.viewport.state/zoom-in)}
           {:shortcut "defmod-+" :title "Zoom in" :handler (on :board.viewport.state/zoom-in)}
           {:shortcut "defmod--" :title "Zoom out" :handler (on :board.viewport.state/zoom-out)}
           {:shortcut "defmod-0" :title "Reset zoom" :handler (on :board.selection.state/reset-zoom)}
           {:shortcut "1" :title "Zoom to content" :handler (on :board.viewport.state/zoom-to-content)}
           {:shortcut "2" :title "Zoom to selection" :handler (on :board.selection.state/zoom-to-selection)}]
          (for [n (range 3 10)]
            {:shortcut (str n) :title (str "Zoom " (int (* 100 (level n))) "%")
             :handler (on :board.viewport.state/update-zoom (level n))})))))

;; Cropping an image: only these keys work (the zoom ones, Escape closes, Enter
;; applies). The arrows nudge the crop rect (Shift for 10).
;; Original: the :kb-mode/image-edit shortcuts (main.js:493434).
(defmethod keyboard/mode-shortcuts :kb-mode/image-edit [_ _context]
  (let [nudge (fn [dx dy step]
                (fn [_ _]
                  (let [{:keys [rect]} (flow/sub @flow/app-db ::crop-editing/editing)]
                    (flow/dispatch-sync ::crop/set-rect (assoc rect :x (+ (:x rect) (* step dx)) :y (+ (:y rect) (* step dy))))
                    true)))]
    {:shortcuts
     (into (vec (zoom-shortcuts true))
           (concat
            [{:shortcut "esc" :title "Close editing" :modal? true
              :handler (fn [_ _] (flow/dispatch-sync ::crop/close-editing-image) true)}
             {:shortcut "enter" :title "Apply crop" :modal? true
              :handler (fn [_ _] (flow/dispatch-sync ::crop/apply-crop) true)}]
            (for [[k dx dy] [["left" -1 0] ["right" 1 0] ["up" 0 -1] ["down" 0 1]]
                  [prefix step] [["" 1] ["shift-" 10]]]
              {:shortcut (str prefix k) :modal? true :handler (nudge dx dy step)})))}))

(defmethod keyboard/mode-shortcuts :kb-mode/board [_ _context]
  {:shortcuts
   (into
   [{:shortcut "shift-/" :title "Show keyboard shortcuts" :when :kb-pred/keyboard-shortcut-modal
     :handler [:app.keyboard.views.help/toggle]}
    {:shortcut "w" :title "Wireframe mode" :when :kb-pred/readwrite
     :handler [:board.toolbar.mode.state/switch-mode :wireframe {:shortcut "w"}]}
    {:shortcut "shift-c" :title "Card mode" :when :kb-pred/readwrite :handler card-mode}
    {:shortcut "q" :title "Diagram mode" :when :kb-pred/readwrite
     :handler [:board.toolbar.mode.state/switch-mode :flowchart {:shortcut "q"}]}
    {:shortcut "c" :title "Select connector tool" :when :kb-pred/readwrite
     :handler [:board.connector.state/select-connector-tool :shortcut "c"]}
    ;; Without write access, c picks the comment tool (with it, c is the connector's).
    {:shortcut "c" :title "Comment tool" :when [:and [:not :kb-pred/readwrite] :kb-pred/comment?]
     :handler [:board.tool.state/select-pri-tool :comment :shortcut "c"]}
    {:shortcut "defmod-alt-m" :title "Add comment" :when :kb-pred/comment?
     :handler (fn [{:keys [viewport-key]} ^js e]
                (.preventDefault e)
                ;; With one object selected it comments on that; else it places a
                ;; comment at the pointer. Original: zVg.
                (if-let [id (flow/sub @flow/app-db :board.selection.state/single-selected-object-id viewport-key)]
                  (flow/dispatch :board.comment.state/start-comment viewport-key
                                 (common.table.comment.state/target @flow/app-db id))
                  (do
                    ;; (Measured afresh: the canvas may have moved with the sidebar.)
                    (flow/dispatch-sync :board.viewport.state/refresh-viewport-rect viewport-key)
                    (when-let [pos (flow/sub @flow/app-db :board.viewport.state/pointer-pos viewport-key)]
                      (flow/dispatch :board.comment.state/start-free-comment viewport-key pos)))))}
    {:shortcut "shift-alt-c" :title "Toggle comment badges"
     :handler (fn [{:keys [viewport-key]} _]
                (flow/dispatch :board.comment.state/toggle-badges (:file-id viewport-key) :show-snackbar? true)
                true)}
    ;; Original: the file-find command's shortcut (g6h/aPd).
    {:shortcut "defmod-f" :title "Search in this board"
     :handler (fn [{:keys [viewport-key]} ^js e]
                (when (flow/sub @flow/app-db :app.api/logged-in?)
                  (.preventDefault e)
                  (flow/dispatch :search.state.combined-menu/open-file-search (:file-id viewport-key))
                  true))}
    {:shortcut "defmod-p" :title "Print board"
     :handler (fn [{:keys [viewport-key]} ^js e]
                (.preventDefault e)
                (board.print.state/print-board! (:file-id viewport-key)))}
    {:shortcut "i" :title "Import image" :when :kb-pred/readwrite
     :handler (fn [{:keys [viewport-key]} _] (board.image.state/pick-image! viewport-key))}
    {:shortcut "t" :title "Select text tool" :when :kb-pred/readwrite
     :handler [:board.text.object.state/select-text-tool :shortcut "t"]}
    {:shortcut "k" :title "Select link tool" :when :kb-pred/readwrite
     :handler [:board.link.state/show-add-link :shortcut "k"]}
    {:shortcut "n" :title "Select sticky note tool" :when :kb-pred/readwrite
     :handler [:board.simple-note.state/select-simple-note-tool :visible? true :shortcut "n"]}
    {:shortcut "h" :title "Freehand pen" :when :kb-pred/readwrite
     :handler [:board.freehand.state/select-freehand-tool :freehand/pen {:shortcut "h"}]}
    {:shortcut "shift-h" :title "Freehand marker" :when :kb-pred/readwrite
     :handler [:board.freehand.state/select-freehand-tool :freehand/marker {:shortcut "shift-h"}]}
    {:shortcut "." :title "Select section tool" :when :kb-pred/readwrite
     :handler [:board.frame.section.state/select-section-tool :shortcut "."]}
    {:shortcut "/" :title "Open add menu" :when :kb-pred/readwrite
     :handler [:board.toolbar.add-menu.s/open-add-menu :shortcut "/"]}
    {:shortcut "defmod-z" :title "Undo" :when :kb-pred/readwrite :handler [:board.undo.state/undo]}
    {:shortcut "defmod-shift-z" :title "Redo" :when :kb-pred/readwrite :handler [:board.undo.state/redo]}
    {:shortcut "defmod-y" :title "Redo" :when :kb-pred/readwrite :handler [:board.undo.state/redo]}
    {:shortcut "defmod-d" :title "Duplicate object" :when :kb-pred/readwrite :handler duplicate}
    {:shortcut "alt-a" :title "Align left" :when :kb-pred/readwrite :handler (align :align-left)}
    {:shortcut "alt-h" :title "Center horizontally" :when :kb-pred/readwrite :handler (align :align-center)}
    {:shortcut "alt-d" :title "Align right" :when :kb-pred/readwrite :handler (align :align-right)}
    {:shortcut "alt-w" :title "Align top" :when :kb-pred/readwrite :handler (align :align-v-top)}
    {:shortcut "alt-v" :title "Center vertically" :when :kb-pred/readwrite :handler (align :align-v-center)}
    {:shortcut "alt-s" :title "Align bottom" :when :kb-pred/readwrite :handler (align :align-v-bottom)}
    {:shortcut "defmod-shift-c" :title "Copy as image"
     :handler (fn [{:keys [viewport-key]} _]
                (board.share.copy-as/copy-as-image! @flow/app-db viewport-key)
                true)}
    {:shortcut "defmod-alt-shift-c" :title "Copy link to object"
     :handler (fn [{:keys [viewport-key]} _]
                (flow/dispatch-sync :board.clipboard.state/copy-link-to-object viewport-key)
                true)}
    {:shortcut "shift-ctrl-c" :title "Capture frame children" :when :kb-pred/readwrite
     :handler (fn [{:keys [viewport-key]} _]
                (flow/dispatch-sync ::capture-frame-children viewport-key)
                true)}
    {:shortcut "defmod-shift-d" :title "Save default style" :when :kb-pred/readwrite
     :handler save-default-style}
    {:shortcut "shift-alt-v" :title "Auto-layout top to bottom" :when :kb-pred/readwrite
     :handler (auto-layout :orientation/td)}
    {:shortcut "shift-alt-h" :title "Auto-layout left to right" :when :kb-pred/readwrite
     :handler (auto-layout :orientation/lr)}
    {:shortcut "]" :title "Bring to front" :when :kb-pred/readwrite :handler (reorder :top)}
    {:shortcut "[" :title "Send to back" :when :kb-pred/readwrite :handler (reorder :bottom)}
    {:shortcut "defmod-]" :title "Bring forward" :when :kb-pred/readwrite :handler (reorder :up)}
    {:shortcut "defmod-[" :title "Send backward" :when :kb-pred/readwrite :handler (reorder :down)}
    {:shortcut "alt-]" :title "Bring to front" :when :kb-pred/readwrite :handler (reorder :top)}
    {:shortcut "alt-[" :title "Send to back" :when :kb-pred/readwrite :handler (reorder :bottom)}
    {:shortcut "defmod-alt-]" :title "Bring forward" :when :kb-pred/readwrite :handler (reorder :up)}
    {:shortcut "defmod-alt-[" :title "Send backward" :when :kb-pred/readwrite :handler (reorder :down)}
    {:shortcut "backspace" :title "Delete object" :when :kb-pred/readwrite :handler delete-selection}
    {:shortcut "delete" :title "Delete object" :when :kb-pred/readwrite :handler delete-selection}
    {:shortcut "enter" :title "Edit object" :when :kb-pred/readwrite :handler edit-object}
    {:shortcut "defmod-r" :title "Edit object" :when :kb-pred/readwrite :handler edit-object}
    {:shortcut "up" :title "Move up / pan canvas" :handler (nudge :up :grid)}
    {:shortcut "down" :title "Move down / pan canvas" :handler (nudge :down :grid)}
    {:shortcut "left" :title "Move left / pan canvas" :handler (nudge :left :grid)}
    {:shortcut "right" :title "Move right / pan canvas" :handler (nudge :right :grid)}
    {:shortcut "shift-up" :title "Move up (large)" :handler (nudge :up :large)}
    {:shortcut "shift-down" :title "Move down (large)" :handler (nudge :down :large)}
    {:shortcut "shift-left" :title "Move left (large)" :handler (nudge :left :large)}
    {:shortcut "shift-right" :title "Move right (large)" :handler (nudge :right :large)}
    {:shortcut "defmod-up" :title "Move up (1px)" :handler (nudge :up :pixel)}
    {:shortcut "defmod-down" :title "Move down (1px)" :handler (nudge :down :pixel)}
    {:shortcut "defmod-left" :title "Move left (1px)" :handler (nudge :left :pixel)}
    {:shortcut "defmod-right" :title "Move right (1px)" :handler (nudge :right :pixel)}
    {:shortcut "defmod-shift-up" :title "Resize height (shrink)" :when :kb-pred/readwrite :handler (resize :height -1)}
    {:shortcut "defmod-shift-down" :title "Resize height (grow)" :when :kb-pred/readwrite :handler (resize :height 1)}
    {:shortcut "defmod-shift-left" :title "Resize width (shrink)" :when :kb-pred/readwrite :handler (resize :width -1)}
    {:shortcut "defmod-shift-right" :title "Resize width (grow)" :when :kb-pred/readwrite :handler (resize :width 1)}
    {:shortcut "defmod-a" :title "Select all objects" :when :kb-pred/readwrite :handler select-all}
    ;; The original binds these while the bar's Bold and Italic buttons show (hKg).
    {:shortcut "defmod-b" :title "Bold" :when :kb-pred/readwrite :handler (toggle-mark :b)}
    {:shortcut "defmod-i" :title "Italic" :when :kb-pred/readwrite :handler (toggle-mark :i)}
    ;; The original binds these through its Group and Ungroup command items (oSg).
    {:shortcut "defmod-g" :title "Group" :when :kb-pred/readwrite
     :handler (fn [{:keys [viewport-key]} _] (flow/dispatch :board.group.state.upd/group-selected-objects viewport-key))}
    {:shortcut "defmod-shift-g" :title "Ungroup" :when :kb-pred/readwrite
     :handler (fn [{:keys [viewport-key]} _] (flow/dispatch :board.group.state.upd/ungroup-selected-objects viewport-key))}
    ;; Original: uSg.
    {:shortcut "shift-l" :title "Lock" :when :kb-pred/readwrite
     :handler (fn [{:keys [viewport-key]} _]
                (when (seq (flow/sub @flow/app-db :board.selection.state/selected-object-ids viewport-key))
                  (flow/dispatch :board.object.state.lock/lock-unlock-selected-objects viewport-key)
                  true))}
    {:shortcut "esc" :title "Exit current context" :handler exit-current-context}]
    ;; Original: uTg.
    (concat (zoom-shortcuts) (clipboard-shortcuts)))})

;; e (a table) and a (an annotation) pick the shape tool's special tools, which
;; place objects of their own (their sec-tools in v2f).
(defmethod keyboard/mode-shortcuts :kb-mode/flowchart-tool [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   [{:shortcut "s" :title "New shape"
     :handler [:board.flowchart.tools.state/select-shape-tool nil :visible? true :generic? true :shortcut "s"]}
    {:shortcut "r" :title "New rectangle"
     :handler [:board.flowchart.tools.state/select-shape-tool :rect :visible? true :shortcut "r"]}
    {:shortcut "u" :title "New pill"
     :handler [:board.flowchart.tools.state/select-shape-tool :pill :visible? true :shortcut "u"]}
    {:shortcut "o" :title "New ellipse"
     :handler [:board.flowchart.tools.state/select-shape-tool :ellipse :visible? true :shortcut "o"]}
    {:shortcut "d" :title "New diamond"
     :handler [:board.flowchart.tools.state/select-shape-tool :diamond :visible? true :shortcut "d"]}
    {:shortcut "l" :title "New divider"
     :handler [:board.flowchart.tools.state/select-shape-tool :divider :visible? false :shortcut "l"]}
    {:shortcut "b" :title "New left brace"
     :handler [:board.flowchart.tools.state/select-shape-tool :left-brace :visible? true :shortcut "b"]}
    {:shortcut "p" :title "New parallelogram"
     :handler [:board.flowchart.tools.state/select-shape-tool :parallelogram :visible? true :shortcut "p"]}
    {:shortcut "g" :title "New triangle"
     :handler [:board.flowchart.tools.state/select-shape-tool :triangle :visible? true :shortcut "g"]}
    {:shortcut "f" :title "New hexagon"
     :handler [:board.flowchart.tools.state/select-shape-tool :hexagon :visible? true :shortcut "f"]}
    {:shortcut "y" :title "New cylinder"
     :handler [:board.flowchart.tools.state/select-shape-tool :cylinder :visible? true :shortcut "y"]}
    {:shortcut "l" :title "New divider"
     :handler [:board.flowchart.tools.state/select-shape-tool :divider :visible? true :shortcut "l"]}
    {:shortcut "j" :title "New cloud"
     :handler [:board.flowchart.tools.state/select-shape-tool :cloud :visible? true :shortcut "j"]}
    {:shortcut "v" :title "New star"
     :handler [:board.flowchart.tools.state/select-shape-tool :star :visible? true :shortcut "v"]}
    {:shortcut "e" :title "New table"
     :handler [:board.flowchart.tools.state/select-shape-tool :table :visible? true :shortcut "e"]}
    {:shortcut "a" :title "New annotation"
     :handler [:board.flowchart.tools.state/select-shape-tool :annotation :visible? true :shortcut "a"]}
    {:shortcut "m" :title "New mindmap"
     :handler [:board.mindmap.state/select-mindmap-tool :shortcut "m"]}
    {:shortcut "x" :title "Icon tool" :handler [:board.icon.state/select-icon-tool :shortcut "x"]}]})

(defn- for-single
  "A handler that runs (f object vk) when the selection is a single object of
  `object-type`. Original: Z5."
  [object-type f]
  (fn [{:keys [viewport-key]} _e]
    (let [objects (flow/sub @flow/app-db :board.selection.state/selected-objects viewport-key)
          object (when (= 1 (count objects)) (first objects))]
      (when (= object-type (get-in object [:data :object-type]))
        (f object viewport-key)))))

(defn- add-note-in-direction
  "Original: KVg."
  [dir]
  (for-single :simple-note
              (fn [note vk]
                (when-not (input-active?)
                  (let [data (simple-note/note-in-direction @flow/app-db vk note dir)]
                    ;; The section the note is in grows to take the new one.
                    (when-let [parent (get-in note [:data :parent-object-id])]
                      (let [[axis size] (if (#{:left :right} dir) [:x :width] [:y :height])]
                        (flow/dispatch :board.quickadd.state/try-to-expand-section parent
                                       (-> (:rect data) (update axis - 24) (update size + 48)))))
                    (flow/dispatch :board.simple-note.state/add-new-note vk data))
                  true))))

(defn- mindmap-action
  "Runs (f node vk) on the single selected mind map node unless its text is
  being edited (the editor handles these keys then)."
  [f]
  (for-single :mindmap (fn [node vk] (when-not (input-active?) (f node vk) true))))

(defn- collapse-selected [{:keys [viewport-key]} _e]
  (board.mindmap.state/toggle-collapse-selected! viewport-key)
  true)

(defmethod keyboard/mode-shortcuts :kb-mode/mindmap [_ _context]
  {:props {:when :kb-pred/readwrite :data {:object-type :mindmap}}
   :shortcuts
   [{:shortcut "tab" :title "Add mindmap child node"
     :handler (mindmap-action #(flow/dispatch :board.mindmap.state/add-child-node %2 (:item-id %1)))}
    {:shortcut "shift-tab" :title "Select mindmap parent"
     :handler (mindmap-action #(flow/dispatch :board.mindmap.state/select-parent %2 (:item-id %1)))}
    {:shortcut "defmod-enter" :title "Add sibling node"
     :handler (mindmap-action #(flow/dispatch :board.mindmap.state/add-sibling %2 (:item-id %1) :before))}
    {:shortcut "defmod-d" :title "Duplicate node"
     :handler (mindmap-action #(flow/dispatch :board.mindmap.state/duplicate-selected-node %2 (:item-id %1)))}
    {:shortcut "alt-enter" :title "Add parent node"
     :handler (mindmap-action #(flow/dispatch :board.mindmap.state/add-parent-node %2 (:item-id %1)))}
    {:shortcut "up" :title "Navigate up" :handler (mindmap-action #(flow/dispatch :board.mindmap.views.interactions/move-to-side %2 %1 :top))}
    {:shortcut "down" :title "Navigate down" :handler (mindmap-action #(flow/dispatch :board.mindmap.views.interactions/move-to-side %2 %1 :bottom))}
    {:shortcut "left" :title "Navigate left" :handler (mindmap-action #(flow/dispatch :board.mindmap.views.interactions/move-to-side %2 %1 :left))}
    {:shortcut "right" :title "Navigate right" :handler (mindmap-action #(flow/dispatch :board.mindmap.views.interactions/move-to-side %2 %1 :right))}
    ;; The original binds these while the bar's Collapse button shows (H0g).
    {:shortcut "defmod-/" :title "Collapse" :handler collapse-selected}
    {:shortcut "defmod-shift-/" :title "Collapse" :handler collapse-selected}
    {:shortcut "shift-f12" :title "Layout mindmap"
     :handler (mindmap-action #(flow/dispatch :board.mindmap.views.interactions/layout-related %2 %1))}]})

;; Original: the :kb-mode/wireframe-tool shortcuts (main.js:507254).
;; Every placeable component has its shortcut from board.wireframe.element.model.
(defmethod keyboard/mode-shortcuts :kb-mode/wireframe-tool [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   (into [{:shortcut "f" :title "New frame" :handler [:board.wireframe.frame.state/select-frame-tool :shortcut "f"]}
          {:shortcut "x" :title "Icon tool" :handler [:board.wireframe.icon.state/select-icon-tool :shortcut "x"]}
          {:shortcut "e" :title "Components" :handler [:board.wireframe.element.state/select-element-tool :shortcut "e"]}]
         (for [{:keys [id name shortcut]} board.wireframe.element.model/elements
               :when (and shortcut (board.wireframe.element.model/placeable id))]
           {:shortcut shortcut :title name
            :handler [:board.wireframe.element.state/select-element id :shortcut shortcut]}))})

;; Original: the :kb-mode/task-tool shortcuts (main.js:498846).
(defmethod keyboard/mode-shortcuts :kb-mode/task-tool [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   [{:shortcut "a" :title "Add card" :handler [:board.plan.task.state/select-task-tool :visible? true :shortcut "a"]}
    {:shortcut "s" :title "Add stack" :handler [:board.plan.stack.state/select-stack-tool :visible? true :shortcut "s"]}
    {:shortcut "x" :title "Icon" :handler [:board.icon.state/select-icon-tool :shortcut "x"]}]})

;; A selected card: ctrl-enter opens it, shift-enter adds one after it (to its stack
;; when it is in one). Original: the :kb-mode/task shortcuts (main.js:498849).
(defmethod keyboard/mode-shortcuts :kb-mode/task [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   [{:shortcut "defmod-enter" :title "Expand task"
     :handler (for-single :task
                          (fn [object vk]
                            (flow/dispatch :board.plan.task.state/visit-task-object vk (:item-id object))
                            true))}
    {:shortcut "shift-enter" :title "Add task"
     :handler (for-single :task
                          (fn [object vk]
                            (if-let [stack-id (get-in object [:data :parent-object-id])]
                              (flow/dispatch :board.plan.stack.state/add-button-clicked vk stack-id)
                              (flow/dispatch :board.plan.task.state/add-card-beside vk (:item-id object)))
                            true))}]})

;; Original: the :kb-mode/notes-tool shortcuts (main.js:495563). The original
;; defines this mode but nothing enters it (the card tool's own shortcut, A,
;; comes from its toolbar item), and nor does the port.
(defmethod keyboard/mode-shortcuts :kb-mode/notes-tool [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   [{:shortcut "a" :title "Note tool" :handler [:board.plan.note.state/select-note-tool :visible? true :shortcut "a"]}
    {:shortcut "s" :title "Stack tool" :handler [:board.plan.stack.state/select-stack-tool :visible? true :shortcut "s"]}
    {:shortcut "x" :title "Icon tool" :handler [:board.icon.state/select-icon-tool :shortcut "x"]}]})

;; A selected note: ctrl-enter expands it, shift-enter adds one after it in its
;; stack; with a stack selected, shift-enter edits its title.
;; Original: the :kb-mode/note shortcuts (main.js:495566).
(defmethod keyboard/mode-shortcuts :kb-mode/note [_ _context]
  {:props {:when :kb-pred/readwrite :data {:object-type :note}}
   :shortcuts
   [{:shortcut "defmod-enter" :title "Expand card"
     :handler (for-single :note
                          (fn [note vk]
                            (flow/dispatch :board.plan.note.state/open-note-modal vk (:item-id note))
                            true))}
    {:shortcut "shift-enter" :title "Add card"
     :handler (for-single :note
                          (fn [note vk]
                            (when-let [stack-id (get-in note [:data :parent-object-id])]
                              (flow/dispatch :board.plan.stack.state/add-note-to-stack vk stack-id)
                              true)))}
    {:shortcut "shift-enter" :title "Edit stack title"
     :handler (for-single :stack
                          (fn [stack vk]
                            (flow/dispatch :board.viewport.state/scroll-object-into-view vk stack :text-rect? true)
                            (flow/dispatch :board.input.state/set-input-object-id (:item-id stack) vk
                                           :autoselect :all :force? true)
                            true))}]})

;; A selected sequence diagram's selected part: Enter edits it (or selects the
;; first), the arrows walk the parts, Shift-arrows move them, Alt-arrows add a
;; participant or shift an event's first end, Cmd-arrows its second, - dashes
;; an event and F flips it. None of them work while its text is edited.
;; Original: the :kb-mode/sequence-diagram shortcuts (main.js:499196-499251).
(defn- sd-action
  "A handler of the selected sequence diagram: (f viewport-key diagram-id sub)
  gives the event to dispatch, or nil when the key isn't for the diagram;
  `sub` is its selected part (nil when none)."
  [f]
  (let [handler (for-single :sequence-diagram
                            (fn [object vk]
                              (let [id (:item-id object)
                                    sub (flow/sub @flow/app-db :board.compound.selection/selected-sub-object id)]
                                (when-let [event (f vk id sub)]
                                  (apply flow/dispatch event)
                                  true))))]
    (fn [ctx e]
      (when-not (flow/sub @flow/app-db :board.input.state/input-active?)
        (handler ctx e)))))

(defn- sd-sub-action
  "As `sd-action` for keys that only apply to a selected part, one of `types`."
  [types f]
  (sd-action (fn [vk id sub]
               (when (and sub (types (:sub-object-type sub)))
                 (f vk id sub)))))

(def ^:private sd "board.sequence-diagram.compound.state")

(defn- sd-event [name] (keyword sd name))

(defmethod keyboard/mode-shortcuts :kb-mode/sequence-diagram [_ _context]
  (let [parts #{:participant :event}
        arrow (fn [k dir]
                {:shortcut k :title (str "Select " (name dir))
                 :handler (sd-sub-action parts (fn [_ id _] [(sd-event "navigate") id dir]))})
        shift-arrow (fn [k dir title]
                      {:shortcut (str "shift-" k) :title title
                       :handler (sd-sub-action parts
                                               (fn [_ id {:keys [sub-object-type]}]
                                                 (when (or (= :event sub-object-type) (#{:left :right} dir))
                                                   [(sd-event "move-selected-part") id dir])))})
        delete (fn [k] {:shortcut k :title "Delete"
                        :handler (sd-sub-action parts (fn [_ id sub] [(sd-event "delete-part") id sub]))})
        shift-end (fn [k title which dir]
                    {:shortcut k :title title
                     :handler (sd-sub-action #{:event} (fn [_ id {:keys [identifier]}] [(sd-event "shift-endpoint") id identifier which dir]))})
        add-or-shift (fn [k title dir]
                       {:shortcut k :title title
                        :handler (sd-sub-action parts
                                                (fn [vk id {:keys [sub-object-type identifier]}]
                                                  (if (= :event sub-object-type)
                                                    [(sd-event "shift-endpoint") id identifier :left dir]
                                                    [(sd-event "add-participant-beside") vk id identifier dir])))})]
    ;; Over the board's own keys (the original's :z-index 1 of each).
    {:props {:when :kb-pred/readwrite :z-index 1}
     :shortcuts
     [{:shortcut "enter" :title "Edit text"
       :handler (sd-action (fn [vk id sub]
                             (when (or sub (diagram/first-sub-object (items-state/get-item @flow/app-db id)))
                               [(sd-event "edit-selected") vk id])))}
      {:shortcut "esc" :title "Clear selection"
       :handler (sd-sub-action parts (fn [_ id _] [(sd-event "clear-selection") id]))}
      (delete "backspace") (delete "delete")
      (arrow "up" :up) (arrow "down" :down) (arrow "left" :left) (arrow "right" :right)
      {:shortcut "defmod-enter" :title "Add event"
       :handler (sd-sub-action parts (fn [vk id _] [(sd-event "add-after-selected") vk id]))}
      (shift-arrow "up" :up "Move event up")
      (shift-arrow "down" :down "Move event down")
      (shift-arrow "left" :left "Slide event left")
      (shift-arrow "right" :right "Slide event right")
      (add-or-shift "alt-left" "Shift first endpoint / Add participant left" :left)
      (add-or-shift "alt-right" "Shift first endpoint / Add participant right" :right)
      (shift-end "defmod-left" "Shift right endpoint left" :right :left)
      (shift-end "defmod-right" "Shift right endpoint right" :right :right)
      {:shortcut "-" :title "Toggle dashed"
       :handler (sd-sub-action #{:event} (fn [_ id {:keys [identifier]}] [(sd-event "toggle-dashed") id identifier]))}
      {:shortcut "f" :title "Flip endpoints"
       :handler (sd-sub-action #{:event} (fn [_ id {:keys [identifier]}] [(sd-event "flip-event") id identifier]))}]}))

;; While the All tools menu is open, each item's one-key shortcut picks it.
;; Original: the :kb-mode/add-menu shortcuts (main.js:491398).
(defmethod keyboard/mode-shortcuts :kb-mode/add-menu [_ _context]
  {:props {:when :kb-pred/readwrite}
   :shortcuts
   (vec (for [{:keys [shortcut on-click disabled? parent?]} (board.toolbar.add-menu.s/items)
              :when (and on-click (not disabled?) (not parent?) (= 1 (count shortcut)))]
          {:shortcut (str/lower-case (first shortcut))
           :handler (fn [& _] (on-click) true)}))})

;; The frame picker's numbers. Original: the :kb-mode/wireframe-frame
;; shortcuts (main.js:506936).
(defmethod keyboard/mode-shortcuts :kb-mode/wireframe-frame [_ _context]
  {:props {:when :kb-pred/readwrite :z-index 1}
   :shortcuts
   (vec (for [[i f] (map-indexed vector board.frame.model/picker-frames)
              :when (< i 9)]
          {:shortcut (str (inc i)) :title (:name f)
           :handler [:board.frame.state/select-frame f :tracking/shortcut (str (inc i))]}))})

(defmethod keyboard/mode-shortcuts :kb-mode/simple-note [_ _context]
  {:props {:when :kb-pred/readwrite :data {:object-type :simple-note}}
   :shortcuts
   [{:shortcut "alt-up" :title "" :handler (add-note-in-direction :up)}
    {:shortcut "alt-down" :title "" :handler (add-note-in-direction :down)}
    {:shortcut "alt-left" :title "" :handler (add-note-in-direction :left)}
    {:shortcut "alt-right" :title "" :handler (add-note-in-direction :right)}]})

(defn- add-shape-in-direction
  "Original: MZg."
  [dir]
  (for-single :shape
              (fn [shape vk]
                (when-not (input-active?)
                  (quickadd/add-in-direction! vk (quickadd/plan @flow/app-db vk shape dir))
                  true))))

(defmethod keyboard/mode-shortcuts :kb-mode/flowchart [_ _context]
  {:props {:when :kb-pred/readwrite :data {:object-type :shape}}
   :shortcuts
   [{:shortcut "alt-up" :title "New shape above" :handler (add-shape-in-direction :up)}
    {:shortcut "alt-down" :title "New shape below" :handler (add-shape-in-direction :down)}
    {:shortcut "alt-left" :title "New shape to the left" :handler (add-shape-in-direction :left)}
    {:shortcut "alt-right" :title "New shape to the right" :handler (add-shape-in-direction :right)}]})
