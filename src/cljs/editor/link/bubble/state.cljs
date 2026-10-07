(ns editor.link.bubble.state
  "The bubble over a link of a doc: with the caret in a link (or at its end), a
  small bar shows where the link goes, and a pencil that opens the link menu on
  it. Original: the link plugin's display of the link under the caret."
  (:require [editor.core.views.input :as input]
            [editor.link.state :as link]
            [uni.flow :as flow]))

(flow/reg-sub ::at (fn [db] (::at db)))

(defn selection-changed
  "The selection of editor `editor-id` moved (from `anchor` to `focus`, each
  [block-id offset]) or the text changed: the bubble is on while the caret is
  in a link."
  [db editor-id vk anchor focus]
  (let [caret (when (and (vector? anchor) (= anchor focus)) anchor)
        o (when caret (input/object db vk editor-id))
        [block-id off] caret
        content (when o (input/block-content o block-id))
        href (when content (link/href-at o caret caret))
        [from to] (when (and href content) (link/link-run content off))]
    (if (and href from)
      (assoc db ::at {:editor-id editor-id :block-id block-id :offset off :href href :from from :to to})
      (dissoc db ::at))))
