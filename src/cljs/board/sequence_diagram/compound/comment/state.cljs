(ns board.sequence-diagram.compound.comment.state
  "Comments on the parts of a sequence diagram: a thread on a participant or
  an event is attached to the pair [diagram-id part-id] (MCh), and its badge
  sits at the top right of the part. Original:
  board.sequence-diagram.compound.comment.state (sub-object-comments UCh,
  sub-object-comment? SCh, sub-object-comment-position TCh;
  main.js:331258-331312, 499098-499110) and the Add or View comment items of
  the part's bar and context menu (iEh, GGg; main.js:331903, 499290)."
  (:require [board.comment.model :as model]
            [board.comment.state :as comments]
            [board.sequence-diagram.compound :as compound]
            [uni.flow :as flow]))

(defn attached-to
  "What a comment on part `part-id` of diagram `id` is attached to. Original: MCh."
  [id part-id]
  [id part-id])

(flow/reg-sub ::sub-object-comments
              ;; The threads on a part, oldest first. Original: UCh.
              (fn [threads & _] threads)
              (fn [file-id id part-id]
                [:board.comment.state/threads-of file-id (attached-to id part-id)]))

(flow/reg-sub ::sub-object-comment?
              ;; Whether a part has a thread. Original: SCh.
              (fn [threads & _] (boolean (seq threads)))
              (fn [file-id id part-id] [::sub-object-comments file-id id part-id]))

;; A part's badge sits at the top right of its box, a little out of it.
;; Original: TCh (the part's rect corner moved by 8 right and 8 up).
(defmethod model/sub-object-anchor :sequence-diagram [object part-id]
  (when-let [{:keys [x y width]} (compound/part-rect object part-id)]
    {:x (+ x width 8) :y (- y 8)}))

;; A comment placed on a part with the comment tool is on the part. Original: OCh.
(defmethod model/sub-object-target :sequence-diagram [object pos]
  (when-let [{:keys [identifier]} (compound/sub-object-at object pos)]
    (attached-to (:item-id object) identifier)))

(defn comment-part
  "Opens the thread on part `part-id` of diagram `id`, or a box for its first
  comment. Original: the Comment item of the part's bar (iEh): kR to the
  thread, or J5 with MCh."
  [db vk id part-id]
  (comments/start-comment db vk (attached-to id part-id)))

(flow/reg-event ::comment-part comment-part)
