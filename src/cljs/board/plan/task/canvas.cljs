(ns board.plan.task.canvas
  "A card on the canvas: its footer (the bell and the assignee) is drawn over
  it. Original: the footer of the :task renderer (Kdn)."
  (:require [account.avatar.state]
            [account.state.user]
            [board.canvas.draw :as draw]
            [board.plan.task.object :as object]
            [board.voting.gfx :as vote-gfx]
            [red.canvas.draw :as canvas-draw]
            [theme.state]
            [uni.flow :as flow]))

(defmethod draw/draw-object :task [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when (and drawn (not (get-in object [:data :overflow?])))
      (let [db @flow/app-db
            board-id (:file-id (:viewport-key deps))
            footer (object/footer-gfx object {:theme (flow/sub db :theme.state/theme board-id)
                                              :user-id (flow/sub db :account.state.user/user-id)
                                              :initials #(some-> (flow/sub db :account.avatar.state/user-avatar %) :initials)})]
        (canvas-draw/draw! ctx footer :color-mapping (:color-mapping flags) :on-load on-load)))
    ;; The votes on it, last. Original: l1g.
    (when drawn (vote-gfx/draw-bubble! ctx object (:vote-bubble deps) (:color-mapping flags)))
    drawn))
