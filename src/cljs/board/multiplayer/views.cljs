(ns board.multiplayer.views
  "Other people on the board: their cursors with name labels and outlines
  around what they have selected; and this client's own pointer and
  selection, shared with them. Original: fch (cursor layer), Nbh/Mbh (one
  cursor) and Jbh/Ibh (the pointer broadcaster), main.js:318729-318830."
  (:require [account.state.user]
            [app.api :as api]
            [board.multiplayer.api :as mp-api]
            [board.multiplayer.state :as mp]
            [board.selection.state]
            [board.viewport.state :as viewport]
            [items.realtime.state :as realtime]
            [items.state]
            [geom.rect :as rect]
            [reagent.core :as r]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private label-font "500 12px Dinsical, system-ui, sans-serif")

(defonce ^:private measure-ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defn- text-width
  "Width of a name label's text. Original: Kbh."
  [text]
  (let [^js ctx @measure-ctx]
    (set! (.-font ctx) label-font)
    (js/Math.ceil (.-width (.measureText ctx text)))))

(defn- cursor
  "One person's pointer: the arrow and their name, kept the same size on
  screen at any zoom (`scale` is board units per pixel). It fades out where
  it was when the pointer leaves the board. Original: Mbh."
  [_user _pos _scale]
  (let [last-pos (r/atom nil)]
    (fn [{:keys [name color]} pos scale]
      (let [shown (or pos @last-pos)
            label (or (not-empty name) "Someone")
            width (text-width label)
            w (+ 16 width)]
        (reset! last-pos shown)
        (when shown
          [:svg {:x (:x shown) :y (:y shown) :width (* scale w) :height (* scale 29)
                 :view-box (str "0 0 " w " 29") :opacity (if pos 1 0)
                 :style {:transition "opacity .2s, x .05s linear, y .05s linear" :overflow :visible}
                 :data-collaborator label}
           [:path {:d "M.514 1.663L2.36 12.666c.148.882 1.286 1.134 1.803.418l2.893-4.007s0 0 0 0L11.8 7.588c.85-.266.956-1.428.159-1.837L1.963.612C1.239.24.376.842.514 1.662z"
                   :stroke "#FFFFFF" :stroke-width 1 :fill color}]
           [:rect {:x 9 :y 12 :width (+ width 7) :height 17 :rx 2 :ry 2 :fill color}]
           [:text {:x 13 :y 24 :text-anchor :start :font-family "Dinsical, system-ui, sans-serif"
                   :font-size 12 :font-weight 500 :fill "#FFFFFF"}
            label]])))))

(defn- selection-outlines
  "Outlines around the objects someone else has selected."
  [file-id {:keys [selection color]} scale]
  (into [:g]
        (for [id selection
              :let [object (<sub :items.state/item file-id id)
                    {:keys [x y width height]} (get-in object [:data :rect])]
              :when (and object (not (:deleted object)) (number? x) (number? width))]
          ^{:key (str id)}
          [:rect {:x x :y y :width width :height height :fill :none :stroke color
                  :stroke-width (* 2 scale) :rx (* 2 scale)}])))

(defn cursors
  "Everyone else's cursors and selections on the board. Original: fch."
  [{:keys [file-id] :as vk}]
  (let [scale (<sub ::viewport/zoom vk)
        users (<sub ::mp/file-users file-id)]
    (if (<sub ::mp-api/force-hide-cursors? vk)
      [:g {:pointer-events :none}]
      [:g {:pointer-events :none}
       (when-not (<sub ::mp-api/force-hide-object-overlays? vk)
         (for [[connection user] users]
           ^{:key (str "s" connection)} [selection-outlines file-id user scale]))
       (for [[connection user] users]
         ^{:key connection} [cursor user (:pos user) scale])])))

(defn broadcaster
  "Shares this client's pointer (while over the canvas) and selection on the
  board. Renders nothing. Original: Jbh/Ibh (notify-pointer-pos)."
  [{:keys [file-id] :as vk}]
  (r/with-let [_ nil]
    (let [over? (<sub ::viewport/pointer-over-canvas? vk)
          pos (when over? (<sub ::viewport/pointer-pos vk))
          visible (<sub ::viewport/visible-canvas-rect vk)
          selection (<sub :board.selection.state/selected-object-ids vk)
          user (<sub :account.state.user/user)
          local (<sub ::mp/local-presence file-id)]
      ;; Told on every render, as the original does (Ibh).
      (flow/dispatch ::mp/notify-pointer-pos file-id (:viewport-id vk)
                     (when (and pos (rect/contains-point? visible pos)) pos))
      (when (api/server-mode?)
       (realtime/send-presence! file-id (cond-> {:pos (:pos local)
                                                :selection (mapv str selection)
                                                :name (or (not-empty (:name user)) (:email user))}
                                         (:input-object local) (assoc :input-object (str (:input-object local)))
                                         (:moving local) (assoc :moving (:moving local))
                                         (:selection-rect local) (assoc :selection-rect (:selection-rect local)))))
      nil)
    (finally (flow/dispatch ::mp/notify-pointer-pos file-id (:viewport-id vk) nil))))
