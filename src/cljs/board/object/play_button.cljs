(ns board.object.play-button
  "The play button on a video: a half-dark disc with a white triangle in the middle of the object,
  50 across at a height of 300 and scaling with it. Used on a video attachment's picture and on
  the card of a video link. Original: g8b (where it is, main.js:203792) and nQf (how it is drawn,
  main.js:279805).")

(defn rect
  "Where the play button of `object` is: {:x :y :width :height :scale}, the object's rect centered
  on its middle. Original: g8b."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        s (/ height 300)
        d (* 50 s)]
    {:x (- (+ x (/ width 2)) (/ d 2)) :y (- (+ y (/ height 2)) (/ d 2)) :width d :height d :scale s}))

(def ^:private triangle
  "M33.524 25.8518L20.524 33.8518C20.363 33.9498 20.182 33.9998 20 33.9998C19.832 33.9998 19.664 33.9578 19.512 33.8728C19.196 33.6958 19 33.3618 19 32.9998V16.9998C19 16.6378 19.196 16.3038 19.512 16.1268C19.829 15.9488 20.215 15.9578 20.525 16.1478L33.525 24.1478C33.82 24.3298 34 24.6518 34 24.9998C34 25.3478 33.82 25.6698 33.524 25.8518Z")

(defn gfx
  "The play button of `object` as hiccup in board coordinates. Original: nQf."
  [object]
  (let [{:keys [x y scale]} (rect object)
        s (str "scale(" scale ")")]
    [:g {:transform (str "translate(" x " " y ")")}
     [:circle {:cx 25 :cy 25 :r 25 :fill "rgba(0,0,0,0.5)" :transform s}]
     [:path {:d triangle :fill "#FFFFFF" :transform s}]]))
