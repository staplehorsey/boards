(ns board.canvas.facets.grid
  "The dot grid, drawn as a repeating pattern. Hidden when the board is
  read-only, the grid is turned off, or zoomed in past 2x (1x outside Firefox)."
  (:require ["/red/canvas/index.js" :as unicanvas]
            [board.canvas.facet :as facet]
            [board.grid.state :as grid]
            [board.toolbar.mode.state :as mode]
            [board.viewport.state :as viewport]
            [goog.userAgent :as ua]
            [items.state.access :as access]
            [theme.model.token :as token]
            [uni.flow :as flow :refer [<sub]]))

(defn grid-opacity [zoom]
  (cond (<= zoom 1) 1
        (and (< zoom 2) ua/GECKO) (/ (js/Math.round (* 10 (- 1 (- zoom 1)))) 10)
        :else 0))

(flow/reg-sub ::grid-opacity grid-opacity (fn [vk] [::viewport/zoom vk]))

(defn- draw-dots
  "Dots every `spacing` across a `tile`-sized square (edges included)."
  [^js ctx spacing tile r fill]
  (let [n (inc (/ tile spacing))]
    (loop [i 0]
      (when (< i n)
        (loop [j 0]
          (when (< j n)
            (.save ctx)
            (.beginPath ctx)
            (.arc ctx (* i spacing) (* j spacing) r 0 (* 2 js/Math.PI))
            (set! (.-fillStyle ctx) fill)
            (.fill ctx)
            (.restore ctx)
            (recur (inc j))))
        (recur (inc i))))))

(defn add [instance]
  (let [vk (facet/viewport-key instance)
        ^js uc (facet/uc instance)
        ^js layer (unicanvas/createPatternLayer uc)
        f (assoc (facet/facet :grid) :layer layer)]
    (facet/track! f :grid
                  (fn []
                    (or (when (and (<sub ::access/can-write-content? (:file-id vk))
                                   (not (<sub ::grid/hide-grid? vk)))
                          (let [m (<sub ::mode/toolbar-mode-for vk)
                                size (grid/grid-mode-size m)]
                            (when (< 1 size)
                              (let [opacity (<sub ::grid-opacity vk)]
                                (when (< 0 opacity)
                                  (let [big (grid/grid-mode-big-size m)
                                        minor (token/token-str :grid-minor m)
                                        major (token/token-str :grid-major m)
                                        tile (or big size)]
                                    (.setPattern layer
                                                 #js {:size #js {:width tile :height tile}
                                                      :draw (if big
                                                              (fn [ctx]
                                                                (set! (.-globalAlpha ctx) opacity)
                                                                (draw-dots ctx size tile 0.6 minor)
                                                                (draw-dots ctx big tile 1 major))
                                                              (fn [ctx]
                                                                (set! (.-globalAlpha ctx) opacity)
                                                                (draw-dots ctx size tile 1 minor)))})
                                    true))))))
                        (.removePattern layer))))
    (facet/add-facet instance f)))
