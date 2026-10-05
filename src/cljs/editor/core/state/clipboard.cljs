(ns editor.core.state.clipboard
  "Pasting into the editor. Original: editor.core.state.clipboard.
  The editor's own copies carry their blocks (hiccup) and paste as they
  were. Pasting goes through common.clipboard.state/handle-paste, to the
  paste-handler of the editor.
  TODO(port): images and attachments."
  (:require [editor.core.model.html :as html-model]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [editor.core.views.input :as input]
            [cljs.reader :as reader]
            [common.clipboard.state :as clipboard]
            [editor.link.state :as link]
            [uni.flow :as flow]))

(defn- url? [s] (boolean (re-find #"^https?://\S+$" s)))

(defn paste-link
  "A pasted URL becomes a link. Original: MKd."
  [db vk object-id anchor focus url]
  (link/insert-link db vk object-id url anchor focus))

(flow/reg-event ::paste-link paste-link)

(defn paste-text
  "Pasted text: a URL links, other text is read as markdown. Original: SKd."
  [db vk object-id anchor focus text]
  (if (url? text)
    (paste-link db vk object-id anchor focus text)
    (input/insert-blocks! db vk object-id anchor focus (mrkdwn/parse-blocks text))))

(flow/reg-event ::paste-text paste-text)

(def hiccup-type
  "The clipboard type the editor's copy keeps its blocks in."
  "application/x-boards-editor")

(defn paste-hiccup
  "Pastes `blocks` ([{:tag :indent :checked? :leaves}], the editor's own
  copy) at the selection. Original: paste-hiccup (gjf)."
  [db vk object-id anchor focus blocks]
  (input/insert-blocks! db vk object-id anchor focus blocks))

(flow/reg-event ::paste-hiccup paste-hiccup)

(defn- read-hiccup [s]
  (when (seq s)
    (try (let [v (reader/read-string s)] (when (and (vector? v) (every? map? v)) v))
         (catch :default _ nil))))

(defn paste
  "What the clipboard holds, pasted at the selection: the editor's own copy
  as it was, else text that reads as markdown is read as markdown, else
  HTML is read as blocks, else the text is pasted. Original: the editor's
  paste-handler (osd), whose branches are in this order."
  [db vk object-id anchor focus {:keys [text html hiccup]}]
  (let [blocks (when (and (seq html) (not (and (seq text) (mrkdwn/markdown-text? text))))
                 (html-model/parse-blocks html))]
    (cond (read-hiccup hiccup) (paste-hiccup db vk object-id anchor focus (read-hiccup hiccup))
          blocks (input/insert-blocks! db vk object-id anchor focus blocks)
          (seq text) (paste-text db vk object-id anchor focus text)
          :else db)))

(flow/reg-event ::paste paste)

(defmethod clipboard/paste-handler :editor
  ;; The editor is the target of a paste. Original: the osd method for the
  ;; editor target.
  [db {:keys [viewport-key editor-id anchor focus]} data]
  (paste db viewport-key editor-id anchor focus data))
