(ns common.comment.state.crud
  "Saving comments. Original: common.comment.state.crud (save-comment,
  main.js:385622). The comment itself is kept by board.comment.state; this
  is the event the comment editor saves through, which then asks for the
  recipients of the thread (common.comment.state.recipients)."
  (:require [board.comment.state :as comments]
            [common.comment.state.recipients]
            [common.reactions.state.emoji]
            [uni.flow :as flow]))

(defn save-comment
  "Saves the text written in a comment editor: a new thread's first comment
  or a reply. Original: save-comment (oRj)."
  [db vk text]
  (-> (comments/send-comment db vk text)
      (flow/dispatch-next :common.reactions.state.emoji/load-emojis)
      (flow/dispatch-next :common.comment.state.recipients/load-attached-to-recipients)))

(flow/reg-event ::save-comment save-comment)
