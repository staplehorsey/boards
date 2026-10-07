(ns board.attachment.canvas
  "A video attachment on the canvas: its play button is drawn on its picture, the hand shows over it,
  and a click on it shows the video's player (board.video.views). Original: the :attachment methods
  of dRf (the play button nQf, main.js:495720), j$g and geh (main.js:495750-495760)."
  (:require [board.attachment.model :as model]
            [board.canvas.draw :as draw]
            [board.canvas.events :as events]
            [board.object.play-button :as play]
            [board.video.state :as video]
            [clojure.string :as str]
            [geom.rect :as rect]
            [red.canvas.draw :as canvas]
            [uni.flow :as flow]))

(defn video?
  "Whether the attachment object is a video, with its picture."
  [object]
  (= :video (model/kind (model/attachment object))))

(defn- on-play-button? [object pos]
  (and (video? object) (rect/contains-point? (play/rect object) pos)))

(defn- picture-url [object] (get-in (model/attachment object) [:metadata :thumbnail-url]))

(defn- missing-notice!
  "A picture whose file will not load: a faint wash and, when it is large enough, the
  notice centered on it. Original: Emh."
  [^js ctx object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        w (- width 10)
        words (str/split "\ud83e\udd89 Sorry, this image is missing" #" ")
        lines (reduce (fn [lines word]
                        (let [cur (peek lines)
                              trial (if (seq cur) (str cur " " word) word)]
                          (if (and (seq cur) (> (.-width (.measureText ctx trial)) w))
                            (conj lines word)
                            (conj (pop lines) trial))))
                      [""] words)]
    (.save ctx)
    (set! (.-fillStyle ctx) "rgba(0,0,0,0.05)")
    (.fillRect ctx x y width height)
    (when (> (* width height) 12600)
      (set! (.-font ctx) "400 14px Dinsical, system-ui, sans-serif")
      (set! (.-fillStyle ctx) "oklch(33% 0.029558 248)")
      (set! (.-textAlign ctx) "center")
      (set! (.-textBaseline ctx) "middle")
      (let [top (+ y 5 (/ (- (- height 10) (* 24 (count lines))) 2))]
        (doseq [[i line] (map-indexed vector lines)]
          (.fillText ctx line (+ x (/ width 2)) (+ top (* 24 i) 12)))))
    (.restore ctx)))

(defmethod draw/draw-object :attachment [ctx object rect deps flags scale on-load]
  (let [drawn ((get-method draw/draw-object :default) ctx object rect deps flags scale on-load)]
    (when (and drawn (model/image? object) (some-> (picture-url object) canvas/image-failed?))
      (missing-notice! ctx object))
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
