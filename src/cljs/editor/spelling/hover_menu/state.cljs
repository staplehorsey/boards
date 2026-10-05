(ns editor.spelling.hover-menu.state
  "The menu over a misspelled word: its suggestions, adding it to the
  dictionary, the settings. Original: editor.spelling.hover-menu.state
  (set-active-mistake, plugin; the replace event i0d)."
  (:require [editor.core.views.input :as input]
            [editor.plugin.hooks :as hooks]
            [editor.selection.dom :as selection-dom]
            [uni.flow :as flow]))

(flow/reg-sub ::active-mistake (fn [db] (::active db)))

(flow/reg-sub ::override-contextbar?
              ;; The board's bar gives way to the menu over a mistake.
              (fn [db] (some? (::active db))))

(defn set-active-mistake
  "The menu shows for `mistake` ({:vk :editor-id :block-id :start :end :text
  :rect}), or closes with nil. Original: set-active-mistake (h9j)."
  [db mistake]
  (if mistake (assoc db ::active mistake) (dissoc db ::active)))

(flow/reg-event ::set-active-mistake set-active-mistake)

(defn replace-mistake
  "Replaces the misspelled text from `start` to `end` of block `block-id`
  with `text`, as an edit of its own. Original: i0d (replace the mistake with
  a suggestion)."
  [db vk editor-id block-id start end text]
  (let [anchor [block-id start]
        focus [block-id end]]
    (-> (input/insert-replacement-text! db vk editor-id anchor focus text)
        (dissoc ::active)
        (flow/dispatch-next ::put-caret))))

(flow/reg-event ::replace-mistake replace-mistake)

(flow/reg-event ::put-caret
                ;; The editor puts the caret where the replacement left it.
                (fn [db]
                  (when-let [f (:place-caret! @selection-dom/current)] (f))
                  db))

(def plugin
  "The hover menu's plugin. Original: p0d (GD of editor.spelling.hover-menu.state/plugin)."
  {:id :editor.spelling.hover-menu.state/plugin})

(defmethod hooks/on-selection-changed-hook :editor.spelling.hover-menu.state/plugin
  ;; The menu goes when the selection moves. Original: XQm's method.
  [db _plugin _editor-id & _]
  (dissoc db ::active))

(defmethod hooks/on-content-changed-hook :editor.spelling.hover-menu.state/plugin
  ;; ... and when the text changes. Original: T6c's method.
  [db _plugin _editor-id & _]
  (dissoc db ::active))
