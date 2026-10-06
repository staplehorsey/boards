(ns board.canvas.pointer.state
  "Applying the surface gesture machine's board effects: panning, drag
  selection and background clicks. Original: Sqe
  (:board.canvas.pointer.state/apply-effects, main.js:240073)."
  (:require [board.comment.state :as comments]
            [board.multiplayer.state :as mp]
            [board.selection.state :as selection]
            [board.viewport.pan.state :as pan]
            [board.viewport.state :as viewport]
            [uni.flow :as flow]))

(defn- panning-here? [db vk]
  (= (:viewport-id vk) (:viewport-id (get-in db [::pan/root :start-pan]))))

(defn- end-pan [db vk]
  (if (panning-here? db vk) (update db ::pan/root dissoc :start-pan) db))

(defn- disarm [db vk]
  (let [start (get-in db [::pan/root :start-pan])]
    (if (and start (not (panning-here? db vk))) db (pan/end-transient-pan db))))

(defn- board-pos [db vk pos] (flow/sub db ::viewport/window->board-pos vk pos))

(defn- normalize-rect
  "Original: kZa."
  [{:keys [x y width height]}]
  {:x (min x (+ x width)) :y (min y (+ y height)) :width (js/Math.abs width) :height (js/Math.abs height)})

(defn apply-effect
  ;; The multiplayer selection rect (mNf/nNf) is sent as presence.
  ;; The comment deselection (Ywd), closing the open comment thread, comes first
  ;; in pan-start, select-start and click-background.
  [db vk [effect arg]]
  (case effect
    :arm (pan/set-quick-pan-mode db {:on? true})
    :disarm (disarm db vk)

    :pan-start
    (let [{:keys [button pos transient?]} arg
          db (comments/close db)
          db (if transient? (pan/set-quick-pan-mode db {:on? true}) db)]
      (assoc-in db [::pan/root :start-pan] {:mouse pos :button button :viewport-id (:viewport-id vk)
                                            :offset (flow/sub db ::viewport/stage-offset vk)}))

    :pan-to
    (if (panning-here? db vk)
      (let [{:keys [mouse offset]} (get-in db [::pan/root :start-pan])
            zoom (flow/sub db ::viewport/zoom vk)]
        (viewport/set-offset db vk {:x (+ (:x offset) (* zoom (- (:x mouse) (:x arg))))
                                    :y (+ (:y offset) (* zoom (- (:y mouse) (:y arg))))}))
      db)

    :pan-end
    (let [{:keys [transient? armed?]} arg
          db (end-pan db vk)]
      (if (and transient? (not armed?)) (disarm db vk) db))

    :select-start
    (let [{:keys [origin baseline]} arg]
      (-> (comments/close db)
          (selection/start-selection-rect vk (board-pos db vk origin) baseline)
          (mp/selection-rect-start (board-pos db vk origin))))

    :select-update
    (let [{:keys [pos shift?]} arg
          p (board-pos db vk pos)]
      (if-let [origin (flow/sub db ::selection/multiselect-origin vk)]
        (selection/set-selection-rect db vk (normalize-rect {:x (:x origin) :y (:y origin)
                                                             :width (- (:x p) (:x origin))
                                                             :height (- (:y p) (:y origin))})
                                      :xor? shift?)
        db))

    :select-end (-> (selection/clear-selection-rect db vk) mp/selection-rect-end)

    :select-cancel
    (-> (selection/set-selected-object-ids db vk (set (:baseline arg)))
        (selection/clear-selection-rect vk)
        mp/selection-rect-end)

    :click-background
    (if (:shift? arg) db (selection/unselect-objects (comments/close db) vk))

    :dispose
    (let [{:keys [phase gesture armed?]} arg
          db (if (= :panning phase) (end-pan db vk) db)
          db (if (or armed? (and (= :panning phase) (:transient? gesture))) (disarm db vk) db)]
      (if (= :drag-selecting phase) (selection/clear-selection-rect db vk) db))

    db))

(defn apply-effects [db vk effects]
  (reduce #(apply-effect %1 vk %2) db effects))

(flow/reg-event ::apply-effects apply-effects)
