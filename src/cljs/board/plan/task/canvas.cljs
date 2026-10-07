(ns board.plan.task.canvas
  "A card on the canvas: its footer (badges, assignee) and stamp are drawn
  over it. Original: the footer of the :task renderer (Kdn)."
  (:require [account.avatar.state]
            [account.state.user]
            [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.present.api]
            [board.present.state]
            [board.plan.task.state]
            [red.content-size]
            [board.plan.note.canvas :as note-canvas]
            [board.text.layout :as layout]
            [items.model :as model]
            [items.state :as items]
            [board.plan.task.object :as object]
            [board.voting.gfx :as vote-gfx]
            [red.canvas.draw :as canvas-draw]
            [theme.state]
            [uni.flow :as flow :refer [<sub]]))

(defmethod draw/object-deps :task [vk object & _]
  ;; The unread comments of the card's task's most unread thread, nil when the
  ;; task has no threads. Original: rRf, with the unread count of the task (Ate).
  (merge ((get-method draw/object-deps :default) vk object)
         (when-let [task-id (get-in object [:data :task-ref :item-id])]
           {:unread (note-canvas/unread-comment-count vk (<sub :items.state/parent-children (:file-id vk)) task-id)})))

(defn- embedded-from
  "The name of the board the task of card `object` is on, when that is not
  the board `board-id` the card is on."
  [db object board-id]
  (let [source (get-in object [:data :task-container-ref :parent-id])]
    (when (and source (not= source board-id))
      (let [t (model/item-label (items/get-item db source))]
        (if (seq t) t "untitled")))))

(defn- embedded-gfx
  "\"Embedded task from <board>\" above the card. Original: the line of Ukh."
  [object board-title]
  (let [{:keys [x y]} (get-in object [:data :rect])]
    [:text {:x x :y (- y 8) :font-size 12 :font-family "Dinsical, system-ui, sans-serif" :fill "oklch(47% 0.032202 248)"}
     (str "Embedded task from " board-title)]))

(defmethod draw/draw-object :task [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when (and drawn (not (get-in object [:data :overflow?])))
      (let [db @flow/app-db
            board-id (:file-id (:viewport-key deps))
            footer (object/footer-gfx object {:theme (flow/sub db :theme.state/theme board-id)
                                              :user-id (flow/sub db :account.state.user/user-id)
                                              :unread (:unread deps)
                                              :measure layout/measure
                                              :initials #(some-> (flow/sub db :account.avatar.state/user-avatar %) :initials)})]
        (canvas-draw/draw! ctx footer :color-mapping (:color-mapping flags) :on-load on-load)
        ;; A card of a task that is on another board says where from.
        (when-let [from (embedded-from db object board-id)]
          (canvas-draw/draw! ctx (embedded-gfx object from) :color-mapping (:color-mapping flags) :on-load on-load))))
    ;; The votes on it, last. Original: l1g.
    (when drawn (vote-gfx/draw-bubble! ctx object (:vote-bubble deps) (:color-mapping flags)))
    drawn))

;; ---------------------------------------------------------------------------
;; Pointer

;; A card takes a press in the pan mode unless the board is presented.
;; Original: $9g for a task.
(defmethod events/clickable-in-pan-mode? :task [vk _ _]
  (not (flow/sub @flow/app-db :board.present.api/presenting? vk)))

;; A click on a card expands it where the board is a link (an embed) or the
;; screen is small (mobile); else the card is selected and edited in place.
;; The expansion is Expand task, which opens a card whose task is deleted.
;; Original: neh for a task (qK, kB -> z6, visit-task-object).
(defmethod events/on-mouse-up :task [vk object e pos]
  (if (or (:embed? vk) (flow/sub @flow/app-db :red.content-size/mini?))
    (flow/dispatch :board.plan.task.state/visit-task-object vk (:item-id object))
    ((get-method events/on-mouse-up :default) vk object e pos)))
