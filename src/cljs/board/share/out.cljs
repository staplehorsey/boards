(ns board.share.out
  "Rendering a board to an image, for the thumbnails of folder pages.
  Original: FRf and its helpers (main.js:279741-280330), as the local host
  adapter calls it (src/bridge.js): the content plus 8 on every side, at up
  to twice the size and 512*512 pixels, in the current color mode.

  The objects are drawn from their stored :gfx like on the canvas
  (board.canvas.draw), clipped to the frames around them, on a canvas-colored
  background (the content's bounds are the spatial index's, Sdc/Ndc).
  The export dialog's options (a transparent background, the frames' content
  only, the watermark) are in render-image."
  (:require [account.avatar.state]
            [board.canvas.draw :as draw]
            [board.frame.model :as frame]
            [board.group.state :as group]
            [board.share.layout :as layout]
            [board.object.model :as object-model]
            [color-mode.state :as color-mode]
            [geom.rect :as rect]
            [items.state :as items]
            [reagent.core :as r]
            [theme.model.token :as token]
            [theme.state :as theme]
            [uni.flow :as flow]
            [workspace.state.get]))

(def ^:private max-pixels-default (* 512 512))
(def ^:private max-dimension 32767)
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

(defn- spatial-rect
  "The rect an object has in the board's spatial index: its full rect plus 5 on
  every side, and a frame's reaching up by ten times the height of its label.
  Original: spatial-index-rect (Ndc, main.js:438508, 472506)."
  [object]
  (when-let [r (object-model/full-rect object)]
    (let [o (rect/outset r {:left 5 :top 5 :right 5 :bottom 5})]
      (if-let [h (and (= :frame (draw/object-type object)) (:height (get-in object [:data :text-rect])))]
        (let [top (- (:y (draw/object-rect object)) (* 10 h))]
          (if (< top (:y o)) (assoc o :y top :height (- (+ (:y o) (:height o)) top)) o))
        o))))

(defn content-rect
  "What the board's thumbnail covers before its margin: the index's bounds
  (Sdc, main.js:205087, taken 5 in from the index rects), plus 1 (EK)."
  [objects]
  (when-let [b (rect/bounding-rect (keep spatial-rect objects))]
    (rect/outset b {:left -4 :top -4 :right -4 :bottom -4})))

(defn- draw-one! [ctx children object flags on-load]
  (let [deps {:draw-editor-canvas-content? true :thumbnail? true}
        r (draw/object-rect object)
        relative? (boolean (and (nil? (draw/gfx object)) (draw/rgfx object) r))]
    (.save ctx)
    ;; What the frames around the object clip it to (board.group.state/object-clip-rect).
    (when-let [{:keys [x y width height]} (group/object-clip-rect children object)]
      (.beginPath ctx)
      (.rect ctx x y width height)
      (.clip ctx))
    ;; An iPhone frame also clips to its rounded screen (children-clip-path, kch).
    (when-not (group/exempt-from-parent-clip? object)
      (loop [o object seen #{}]
        (when-let [p (get children (draw/parent-object-id o))]
          (when-not (seen (:item-id p))
            (when-let [d (and (= :frame (draw/object-type p)) (frame/children-clip-path p {:x 0 :y 0}))]
              (.clip ctx (js/Path2D. d)))
            (recur p (conj seen (:item-id p)))))))
    (when relative? (.translate ctx (:x r) (:y r)))
    (try
      (draw/draw-object ctx object {:x 0 :y 0} deps flags 1 on-load)
      (when (draw/draw-object-overlay? object deps)
        (draw/draw-object-overlay ctx object {:x 0 :y 0} deps flags 1 on-load))
      (catch :default e (js/console.error "render-gfx error" e)))
    (.restore ctx)))

(defonce ^:private mark-image
  (delay (js/Promise. (fn [resolve _]
                        (let [img (js/Image.)]
                          (set! (.-onload img) #(resolve img))
                          (set! (.-onerror img) #(resolve nil))
                          (set! (.-src img) "/s/images/boards-export-mark.svg"))))))

(defn watermark?
  "Whether the exports carry the Boards mark: the workspace has neither the
  advanced export, a trial nor a subscription. Original: yQf with the
  advanced-export, active-trial? and account-sub-id features."
  [db]
  (let [ws (flow/sub db :workspace.state.get/active-workspace)
        features (:plan-features ws)]
    (not (or (get features :advanced-export) (get features :active-trial?) (:account-sub-id ws)))))

(defn render-image
  "A promise of a PNG blob of the board's objects, or nil for an empty board.
  `progress` is called with 0..1. Original: FRf. Options: `:ids` limits it to
  those objects (the selection, bounded by their own rects instead of the
  index's), `:scale` and `:max-pixels` bound the image (the thumbnails' 2x
  and 512*512, the export's size and 32767 by 32767 / 2^28 pixels, WQf),
  `:transparent?` leaves the canvas color out, `:content-only?` and `:frames?`
  bound a frame's export by its content (board.share.layout) and `:watermark?`
  adds the Boards mark under the content; `:no-garbage-rect?` answers nil for
  an empty board instead of a blank 42px square."
  [children {:keys [color-mapping progress on-load ids scale max-pixels transparent? content-only? frames? watermark? frame-names? no-garbage-rect?]
             :or {scale max-scale max-pixels max-pixels-default}}]
  (let [objects (cond->> (drawable-objects children)
                  ids (filter #(contains? ids (:item-id %))))
        content (if ids
                  (rect/bounding-rect (keep #(layout/object-bounds {:content-only? content-only? :frames? frames?} %) objects))
                  ;; An empty board is a 42px square of its canvas (EK's rect when there are no
                  ;; bounds), so its export is a small blank image rather than nothing.
                  (or (content-rect objects) (when-not no-garbage-rect? {:x 0 :y 0 :width 42 :height 42})))]
    (if-not content
      (js/Promise.resolve nil)
      (-> (if watermark? @mark-image (js/Promise.resolve nil))
          (.then
           (fn [mark]
             (let [{mark-rect :mark bounds :rect}
                   (when mark (layout/watermark-layout content {:width (.-width mark) :height (.-height mark)}))
                   {:keys [x y width height]} (or bounds (layout/plain-rect content content-only?))
                   scale (max (js/Math.min scale (/ max-dimension width) (/ max-dimension height)
                                           (js/Math.sqrt (/ max-pixels (* width height))))
                              0)
                   canvas (js/document.createElement "canvas")]
               (set! (.-width canvas) (js/Math.max 1 (js/Math.round (* width scale))))
               (set! (.-height canvas) (js/Math.max 1 (js/Math.round (* height scale))))
               (let [ctx (.getContext canvas "2d")
                     n (count objects)
                     flags {:color-mapping color-mapping}]
                 (.scale ctx scale scale)
                 (.translate ctx (- x) (- y))
                 (when progress (progress 0))
                 ;; The board's canvas color behind the objects (GRc with the canvas data-fill).
                 (when (and color-mapping (not transparent?))
                   (set! (.-fillStyle ctx) (color-mapping (token/token-str :canvas :canvas)))
                   (.fillRect ctx x y width height))
                 (doseq [[i o] (map-indexed vector objects)]
                   (draw-one! ctx children o flags on-load)
                   (when progress (progress (/ (inc i) (max n 1)))))
                 ;; The names of the sections above them (the canvas has them apart from the frames).
                 (when frame-names?
                   (doseq [o objects :when (and (= :frame (draw/object-type o)) (seq (get-in o [:data :text])))]
                     (let [{fx :x fy :y} (draw/object-rect o)]
                       (set! (.-font ctx) "600 22px Dinsical, system-ui, sans-serif")
                       (set! (.-fillStyle ctx) "#697d8f")
                       (set! (.-textBaseline ctx) "alphabetic")
                       (.fillText ctx (get-in o [:data :text]) (+ fx 2) (- fy 10)))))
                 (when mark-rect
                   (.drawImage ctx mark (:x mark-rect) (:y mark-rect) (:width mark-rect) (:height mark-rect)))
                 (when progress (progress 1))
                 (js/Promise. (fn [resolve _] (.toBlob canvas resolve "image/png")))))))))))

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
        ;; The authors' avatars load after the first draw.
        avatars (:account.avatar.state/avatars db)
        {old-children :children old-mode :mode old-avatars :avatars} (get @thumbnails board-id)]
    (when (and (not (contains? @busy board-id))
               (not (and (identical? old-children children) (= old-mode mode) (identical? old-avatars avatars))))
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
                                 {:children children :mode mode :avatars avatars :url (when blob (js/URL.createObjectURL blob))})
                          (when old (js/URL.revokeObjectURL old)))))
               (.catch #(js/console.warn "Thumbnail unavailable" %))
               (.finally #(swap! busy disj board-id)))))
       0))))
