(ns editor.core.state.clipboard
  "Pasting into the editor. Original: editor.core.state.clipboard.
  TODO(port): pasting the editor's own copies (paste-hiccup), images and
  attachments."
  (:require [editor.core.model.html :as html-model]
            [editor.core.model.ser.mrkdwn :as mrkdwn]
            [editor.core.views.input :as input]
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

(defn paste
  "What the clipboard holds, pasted at the selection: text that reads as
  markdown is read as markdown, else HTML is read as blocks, else the text
  is pasted. Original: the editor's paste-handler (osd), whose branches
  are in this order."
  [db vk object-id anchor focus {:keys [text html]}]
  (let [blocks (when (and (seq html) (not (and (seq text) (mrkdwn/markdown-text? text))))
                 (html-model/parse-blocks html))]
    (cond blocks (input/insert-blocks! db vk object-id anchor focus blocks)
          (seq text) (paste-text db vk object-id anchor focus text)
          :else db)))

(flow/reg-event ::paste paste)
