(ns board.attachment.canvas
  "A video attachment on the canvas: its play button is drawn on its picture, the hand shows over it,
  and a click on it shows the video's player (board.video.views). Original: the :attachment methods
  of dRf (the play button nQf, main.js:495720), j$g and geh (main.js:495750-495760)."
  (:require [board.attachment.model :as model]
            [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.object.play-button :as play]
            [board.video.state :as video]
            [geom.rect :as rect]
            [red.canvas.draw :as canvas]
            [uni.flow :as flow]))

(defn video?
  "Whether the attachment object is a video, with its picture."
  [object]
  (= :video (model/kind (model/attachment object))))

(defn- on-play-button? [object pos]
  (and (video? object) (rect/contains-point? (play/rect object) pos)))

(defmethod draw/draw-object :attachment [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when (and drawn (video? object) (get-in object [:data :gfx]))
      (canvas/draw! ctx (play/gfx object) :on-load on-load :color-mapping (:color-mapping flags)))
    drawn))

(defmethod draw/cursor :attachment [vk object pos]
  (if (on-play-button? object pos)
    :pointer
    ((get-method draw/cursor :default) vk object pos)))

(defmethod events/on-click :attachment [_vk object ^js e pos]
  (when (and (not= 2 (.-button e)) (on-play-button? object pos))
    (flow/dispatch ::video/show-player (:item-id object))
    (.preventDefault e)))
