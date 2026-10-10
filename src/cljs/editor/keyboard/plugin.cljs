(ns editor.keyboard.plugin
  "The keyboard plugin of the full editor: the shortcuts of the marks (mod-B,
  mod-I, mod-shift-X strikethrough, mod-shift-K code, mod-shift-H highlight),
  of indenting the selection (mod-ctrl-[ and mod-ctrl-]) and of copying
  (a doc's copy as Markdown, mod-shift-C, and a link to the block,
  mod-alt-shift-C), and Escape, which lets go of the editor's focus.
  Original: editor.keyboard.plugin (plugin TQ; its on-key-down-shared methods
  main.js:453962-454042)."
  (:require [editor.contextbar.state]
            [editor.core.state.focus]
            [editor.selection.dom]
            [editor.core.state.hover]
            [editor.core.state.indent]
            [editor.core.state.upd]
            [editor.core.views.input :as input]
            [editor.plugin.behavior :as behavior]
            [uni.flow :as flow]))

(def plugin {:id :editor.keyboard.plugin/plugin})

(defn- mod? [^js e] (or (.-metaKey e) (.-ctrlKey e)))

(defn- mark!
  "Toggles `mark` on the selection (or what is typed next). Original: EU."
  [mark {:keys [vk editor-id selection caret-after!]} ^js e]
  (.preventDefault e)
  (when-let [[anchor focus] selection]
    (flow/dispatch-sync :editor.core.state.upd/toggle-wrap-selection vk editor-id mark anchor focus)
    (when (map? (input/caret @flow/app-db))
      (caret-after!)))
  true)

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "b"] [_ ctx e]
  (when (and (mod? e) (not (.-altKey e))) (mark! :b ctx e)))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "i"] [_ ctx e]
  (when (and (mod? e) (not (.-altKey e)) (not (.-shiftKey e))) (mark! :i ctx e)))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "x"] [_ ctx e]
  (when (and (mod? e) (not (.-altKey e)) (.-shiftKey e)) (mark! :s ctx e)))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "k"]
  ;; Not in a code block, whose text is code already.
  [_ {:keys [vk editor-id selection] :as ctx} e]
  (when (and (mod? e) (not (.-altKey e)) (.-shiftKey e))
    (let [o (input/object @flow/app-db vk editor-id)
          tag (some-> selection second first (as-> id (get-in o [:data :content id :tag])))]
      (when (not= :code-block tag) (mark! :code ctx e)))))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "h"] [_ ctx e]
  (when (and (mod? e) (not (.-altKey e)) (.-shiftKey e)) (mark! :highlight ctx e)))

(defn- indent! [event {:keys [vk editor-id selection caret-after!]} ^js e]
  (when (and (mod? e) (.-ctrlKey e) (not (.-shiftKey e)) selection)
    (.preventDefault e)
    (let [[anchor focus] selection]
      (flow/dispatch-sync event vk editor-id anchor focus)
      (caret-after!)
      true)))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "["] [_ ctx e]
  (indent! :editor.core.state.indent/dedent-selection ctx e))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "]"] [_ ctx e]
  (indent! :editor.core.state.indent/indent-selection ctx e))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "c"]
  ;; In a doc: copy as Markdown, and a link to the block. Original: the "c" method (JLd, KLd).
  [_ {:keys [vk editor-id selection]} ^js e]
  (when (and (:page? vk) (mod? e) (.-shiftKey e) selection)
    (.preventDefault e)
    (let [[anchor focus] selection]
      ;; (The events are the formatting state's, which needs the editor's state, which has this plugin.)
      (flow/dispatch (keyword "editor.selection.plugin.contextbar.formatting.state"
                              (if (.-altKey e) "copy-link-to-block" "copy-as-markdown"))
                     vk editor-id anchor focus)
      true)))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "enter"]
  ;; In a doc: mod-Enter checks the checklist items of the selection (or unchecks them).
  ;; Original: the list blocks' toggle-checked.
  [_ {:keys [vk editor-id selection]} ^js e]
  (when (and (:page? vk) (mod? e) (not (.-shiftKey e)) (not (.-altKey e)) selection)
    (let [o (input/object @flow/app-db vk editor-id)
          [[sid _] [eid _]] (apply input/ordered o selection)
          from (drop-while #(not= % sid) (map key (input/sorted-blocks o)))
          ids (filter #(= :checklist (get-in o [:data :content % :tag]))
                      (distinct (concat (take-while #(not= % eid) from) [eid])))]
      (.preventDefault e)
      (when (seq ids)
        (flow/dispatch-sync :editor.core.views.input/toggle-checked editor-id (vec ids)))
      true)))

(defmethod behavior/on-key-down-shared [:editor.keyboard.plugin/plugin "escape"]
  ;; The editor lets go of the keyboard. Original: the "esc" method.
  [_ {:keys [vk editor-id]} _e]
  (flow/dispatch :editor.core.state.hover/set-hover-block-id nil)
  ;; An open search menu closes with it.
  (when (flow/sub @flow/app-db (keyword "editor.ref.plugins.search-menu.state" "open"))
    (flow/dispatch (keyword "editor.ref.plugins.search-menu.state" "close")))
  ;; (Leaving a doc's focus mode is the page's: it keeps the focus.)
  (when-not (flow/sub @flow/app-db (keyword "page.zen-mode.state" "any-zen-mode?"))
    (if (or (:page? vk) (:draft-id vk))
      ;; A doc's editor lets go of its bar and its focus.
      (do (flow/dispatch :editor.contextbar.state/remove-usage editor-id)
          (flow/dispatch :editor.core.state.focus/set-dom-focus editor-id false)
          (flow/dispatch :editor.selection.dom/sync-selection! editor-id)
          (flow/dispatch :editor.core.state.focus/set-focus-dom-input-on-update editor-id false))
      ;; At once, as the original's Wr (dispatch, then flush): a second Esc right after it
      ;; reaches the board with nothing in input, and unselects (two quick Escs leave no selection).
      (flow/dispatch-sync :editor.core.state.focus/clear-focus)))
  nil)
