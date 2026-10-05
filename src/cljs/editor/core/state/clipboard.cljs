(ns editor.core.state.clipboard
  "Pasting into the editor. Original: editor.core.state.clipboard.
  TODO(port): pasting the editor's own copies (paste-hiccup), HTML from
  other apps, images and attachments."
  (:require [editor.core.model.ser.mrkdwn :as mrkdwn]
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
