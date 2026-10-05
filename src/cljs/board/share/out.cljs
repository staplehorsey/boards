(ns board.share.out
  "Rendering a board to an image, for the thumbnails of folder pages.
  Original: FRf and its helpers (main.js:279741-280330), as the local host
  adapter calls it (src/bridge.js): the content plus 8 on every side, at up
  to twice the size and 512*512 pixels, in the current color mode.

  The objects are drawn from their stored :gfx like on the canvas
  (board.canvas.draw), clipped to the frames around them (an iPhone frame's
  rounded screen clips to its rect only). TODO(port): the watermark and background options of the export dialog."
  (:require [board.canvas.draw :as draw]
            [board.group.state :as group]
            [color-mode.state :as color-mode]
            [geom.rect :as rect]
            [items.state :as items]
            [reagent.core :as r]
            [theme.model.token :as token]
            [theme.state :as theme]
            [uni.flow :as flow]))

(def ^:private margin 8)
(def ^:private max-pixels (* 512 512))
(def ^:private max-scale 2)

(defn set-image-progress
  "Original: SQf."
  [db progress]
  (assoc-in db [::root :image-progress] progress))

(flow/reg-event ::set-image-progress set-image-progress)

(defn- compare-orders [a b]
  (loop [a (seq a) b (seq b)]
    (cond (and (nil? a) (nil? b)) 0
          (nil? a) -1
          (nil? b) 1
          :else (let [c (compare (first a) (first b))]
                  (if (zero? c) (recur (next a) (next b)) c)))))

(defn drawable-objects
  "The objects of a board that draw, bottom first."
  [children]
  (->> (vals children)
       (filter #(and (= :object (:item-type %)) (not (draw/deleted? %)) (draw/draw-object? %)))
       (sort-by draw/order compare-orders)))

(defn content-rect [objects]
  (rect/bounding-rect (keep draw/object-rect objects)))

(defn- draw-one! [ctx children object flags on-load]
  (let [deps {:draw-editor-canvas-content? true}
        r (draw/object-rect object)
        relative? (boolean (and (nil? (draw/gfx object)) (draw/rgfx object) r))]
    (.save ctx)
    ;; What the frames around the object clip it to (board.group.state/object-clip-rect).
    (when-let [{:keys [x y width height]} (group/object-clip-rect children object)]
      (.beginPath ctx)
      (.rect ctx x y width height)
      (.clip ctx))
    (when relative? (.translate ctx (:x r) (:y r)))
    (try
      (draw/draw-object ctx object {:x 0 :y 0} deps flags 1 on-load)
      (when (draw/draw-object-overlay? object deps)
        (draw/draw-object-overlay ctx object {:x 0 :y 0} deps flags 1 on-load))
      (catch :default e (js/console.error "render-gfx error" e)))
    (.restore ctx)))

(defn render-image
  "A promise of a PNG blob of the board's objects, or nil for an empty board.
  `progress` is called with 0..1. Original: FRf."
  [children {:keys [color-mapping progress on-load]}]
  (let [objects (drawable-objects children)
        content (content-rect objects)]
    (if-not content
      (js/Promise.resolve nil)
      (let [{:keys [x y width height]} (rect/outset content {:left margin :top margin :right margin :bottom margin})
            scale (min max-scale (js/Math.sqrt (/ max-pixels (* width height))))
            canvas (js/document.createElement "canvas")]
        (set! (.-width canvas) (js/Math.max 1 (js/Math.ceil (* width scale))))
        (set! (.-height canvas) (js/Math.max 1 (js/Math.ceil (* height scale))))
        (let [ctx (.getContext canvas "2d")
              n (count objects)
              flags {:color-mapping color-mapping}]
          (.scale ctx scale scale)
          (.translate ctx (- x) (- y))
          (when progress (progress 0))
          (doseq [[i o] (map-indexed vector objects)]
            (draw-one! ctx children o flags on-load)
            (when progress (progress (/ (inc i) n))))
          (js/Promise. (fn [resolve _] (.toBlob canvas resolve "image/png"))))))))

(defn color-mapping
  "The token colors of the board's theme in the current color mode."
  [db board-id]
  (let [t (flow/sub db ::theme/theme board-id)]
    (if (= :dark (flow/sub db ::color-mode/effective-color-mode))
      (token/dark-color-map t)
      (token/light-color-map t))))

(defonce ^{:doc "{board-id {:children :mode :url}}"} thumbnails (r/atom {}))
(defonce ^:private busy (atom #{}))

(defn refresh-thumbnail!
  "Renders the board's thumbnail unless it is current; read `thumbnails`.
  Original: the host adapter's Tbi."
  [board-id]
  (let [db @flow/app-db
        children (items/children db board-id)
        mode (flow/sub db ::color-mode/effective-color-mode)
        {old-children :children old-mode :mode} (get @thumbnails board-id)]
    (when (and (not (contains? @busy board-id))
               (not (and (identical? old-children children) (= old-mode mode))))
      (swap! busy conj board-id)
      (js/setTimeout
       (fn []
         (let [rerenders (atom 0)]
           (-> (render-image children {:color-mapping (color-mapping db board-id)
                                       :progress #(flow/dispatch ::set-image-progress % :quiet)
                                       ;; Images load after the first draw.
                                       :on-load (fn []
                                                  (when (< @rerenders 3)
                                                    (swap! rerenders inc)
                                                    (swap! thumbnails update board-id dissoc :children)))})
               (.then (fn [blob]
                        (let [old (get-in @thumbnails [board-id :url])]
                          (swap! thumbnails assoc board-id
                                 {:children children :mode mode :url (when blob (js/URL.createObjectURL blob))})
                          (when old (js/URL.revokeObjectURL old)))))
               (.catch #(js/console.warn "Thumbnail unavailable" %))
               (.finally #(swap! busy disj board-id)))))
       0))))
