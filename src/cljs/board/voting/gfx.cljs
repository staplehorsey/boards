(ns board.voting.gfx
  "The vote bubble an object wears on its sprite: a circle in the bottom right
  corner with the number of votes, ringed in a stroke that fades with the
  share of the most voted object's votes. Original: board.voting.gfx
  (vote-rect-padding bqf, the bubble's rect cqf) and l1g, which the note,
  task and simple-note draws call (main.js:313987, 472964-472985, 473212)."
  (:require [board.plan.note.object :as note]
            [theme.model.token :as token]))

(def ^:private paddings
  "The room kept at the right and the bottom by the text size. Original: JZm
  and RZm; sizes without a row have none."
  {:xs {:right 4 :bottom 4} :s {:right 4 :bottom 4} :m {:right 10 :bottom 7} :l0 {:right 10 :bottom 10}})

(defn padding
  "The right and bottom padding of the bubble's rect on `object`: the size of
  its text for notes and tasks, 10 and 10 for everything else. Original:
  vote-rect-padding."
  [object]
  (case (get-in object [:data :object-type])
    (:simple-note :task :note) (get paddings (get-in object [:data :style :font-size] :m) {:right 0 :bottom 0})
    {:right 10 :bottom 10}))

(def ^:private box 40)

(defn bubble-circle
  "The bubble's circle {:cx :cy :r}: a 40 by 40 box held to the right and the
  bottom of the object's rect inside its padding. Original: cqf with yYa."
  [object]
  (if (= :note (get-in object [:data :object-type]))
    (note/vote-circle object)
    (let [{:keys [x y width height]} (get-in object [:data :rect])
          {:keys [right bottom]} (padding object)
          r (/ box 2)]
      {:cx (- (+ x width) right r) :cy (- (+ y height) bottom r) :r r})))

(defn- color-of [object] (or (get-in object [:data :style :color]) :default))

(defn draw-bubble!
  "Draws the bubble of `{:count n :max m}` (the object's own votes, or the votes
  of everyone on it and the most any object got) on `ctx`. Original: l1g."
  [^js ctx object {n :count m :max} color-mapping]
  (when (and n (pos? n))
    (let [{:keys [cx cy r]} (bubble-circle object)
          color (color-of object)
          ;; A sprite records token colors; the theme resolves them when it is painted.
          css (fn [t] (let [s (token/token-str t color)] (or (when color-mapping (color-mapping s)) s)))
          share (if m (/ n m) 1)]
      (.save ctx)
      (.save ctx)
      (set! (.-shadowColor ctx) "rgba(0,0,0,0.2)")
      (set! (.-shadowBlur ctx) 14)
      (set! (.-shadowOffsetX ctx) 0)
      (set! (.-shadowOffsetY ctx) 4)
      (.beginPath ctx)
      (.arc ctx cx cy r 0 (* 2 js/Math.PI))
      (set! (.-fillStyle ctx) (css :voting-bubble-bg))
      (.fill ctx)
      (.restore ctx)
      (.beginPath ctx)
      (.arc ctx cx cy (- r 3) 0 (* 2 js/Math.PI))
      (set! (.-lineWidth ctx) 2)
      (set! (.-globalAlpha ctx) (js/Math.max share 0.2))
      (set! (.-strokeStyle ctx) (css :voting-accent))
      (.stroke ctx)
      (set! (.-globalAlpha ctx) 1)
      (set! (.-font ctx) "500 18px Dinsical, system-ui, sans-serif")
      (set! (.-fillStyle ctx) (css :voting-accent))
      (set! (.-textAlign ctx) "center")
      (.fillText ctx (str n) cx (+ cy 6))
      (.restore ctx))))
