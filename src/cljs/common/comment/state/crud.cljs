(ns common.comment.state.crud
  "Saving comments. Original: common.comment.state.crud (save-comment,
  main.js:385622). The comment itself is kept by board.comment.state; this
  is the event the comment editor saves through, which then asks for the
  recipients of the thread (common.comment.state.recipients)."
  (:require [board.comment.state :as comments]
            [items.state]
            [common.comment.state.read-cursor]
            [common.comment.state.recipients]
            [common.reactions.state.emoji]
            [uni.flow :as flow]))

(defn save-comment
  "Saves the text written in a comment editor: a new thread's first comment
  or a reply. Original: save-comment (oRj)."
  [db vk text]
  (let [db (comments/send-comment db vk text)]
    (-> db
        (flow/call-event :common.reactions.state.emoji/load-emojis)
        (flow/call-event :common.comment.state.recipients/load-attached-to-recipients (comments/open-item-id db)))))

(flow/reg-event ::save-comment save-comment)

(defn add-comment-with-props
  "Opens a reply that quotes comment `comment-id` (the comment menu's Quote
  reply); the emojis and the reply's recipients load for it."
  [db comment-id]
  (let [db (comments/start-quote db comment-id)]
    (-> db
        (flow/call-event :common.reactions.state.emoji/load-emojis)
        (flow/call-event :common.comment.state.recipients/load-reply-recipients (comments/open-item-id db)))))

(flow/reg-event ::add-comment-with-props add-comment-with-props)

(defn resolve-comment
  "Resolves the thread of comment `root-id`, which then counts as read."
  [db root-id]
  (let [board-id (:parent-id (items.state/get-item db root-id))]
    (-> (comments/resolve-thread db root-id)
        (flow/dispatch-next :common.comment.state.read-cursor/set-read-cursor board-id root-id))))

(flow/reg-event ::resolve-comment resolve-comment)
