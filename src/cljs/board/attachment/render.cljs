(ns board.attachment.render
  "Rendering an :attachment object: a picture (an image, or a video's poster
  frame) fills its rect; any other file is a card with a type icon, its name
  and its type and size. Original: the :attachment render-object method
  (SUe / RUe, main.js:257338-257400) with the card's drawing (QUe)."
  (:require [board.attachment.model :as model]
            [board.object.render :as render]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [clojure.string :as str]
            [theme.model.token :as token]))

(def font-family "Dinsical, system-ui, sans-serif")

(def card-size
  "A file card's size before it is resized. Original: VUe."
  {:width 400 :height 56})

(defn- picture-url
  "Where the picture is read from: the thumbnail stored for it."
  [object]
  (get-in (model/attachment object) [:metadata :thumbnail-url]))

(defn- picture-gfx
  "Original: the :svg.image group of an image attachment, with the frame
  behind it. A cropped picture (`crop`, fractions of the whole) is drawn
  larger than the rect, shifted so the cropped part fills it; the svg clips
  the rest. A turned picture (angle) is drawn in its own axes, turned about
  its middle, and the svg's view box shows the turned picture; a flipped one
  is mirrored the same way (scale -1)."
  [object url theme caption]
  (let [rect (get-in object [:data :rect])
        framed? (model/framed? object)
        {:keys [x y width height]} (if framed? (rect/inset rect (let [p model/frame-padding] {:left p :top p :right p :bottom p})) rect)
        crop (get-in object [:data :crop])
        angle (get-in object [:data :angle] 0)
        turned? (model/turned? object)
        flip-x (if (get-in object [:data :flip-h]) -1 1)
        flip-y (if (get-in object [:data :flip-v]) -1 1)
        ;; The picture's own axes: its size as it was added (the svg's view box
        ;; scales it to the rect), or the rect's, a quarter turn swapping its sides.
        size (get-in object [:data :size])
        [w h] (if (and size (not crop) (pos? (:width size)) (pos? (:height size)))
                [(:width size) (:height size)]
                (if turned? [height width] [width height]))
        [vw vh] (if turned? [h w] [w h])
        iw (if crop (/ w (:width crop)) w)
        ih (if crop (/ h (:height crop)) h)
        ix (if crop (- (* (:x crop) iw)) 0)
        iy (if crop (- (* (:y crop) ih)) 0)
        plain? (and (zero? angle) (= 1 flip-x flip-y))
        [ox oy] (if (or plain? (not crop)) [(+ ix (/ iw 2)) (+ iy (/ ih 2))] [(/ w 2) (/ h 2)])
        [bg-tok bg] (render/color-of theme :attachment-bg :default)]
    [:g
     (when framed?
       [:rect (assoc (select-keys rect [:x :y :width :height]) :rx 3 :ry 3 :data-fill bg-tok :fill bg)])
     [:svg.image {:x x :y y :width width :height height
                  :view-box (str (/ (- w vw) 2) " " (/ (- h vh) 2) " " vw " " vh)}
      ;; The transform's attributes are strings in the original's data.
      [:image {:x ix :y iy :width iw :height ih :xlink-href url
               "transform-origin" (str ox " " oy)
               "transform" (str "rotate(" angle ") scale(" flip-x " " flip-y ")")}]]
     caption]))

(def ^:private icon-paths
  ["M3 4L6 1L16 1C16.5523 1 17 1.44772 17 2V4"
   "M3 17V18C3 18.5523 3.44772 19 4 19H16C16.5523 19 17 18.5523 17 18V17"])

(defn- card-gfx
  "Original: QUe."
  [object theme]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        attachment (model/attachment object)
        id (str (:item-id object))
        deleted? (= :deleted (:state attachment))
        [bg-tok bg] (render/color-of theme :attachment-bg :default)
        [border-tok border] (render/color-of theme :attachment-border :default)
        [text-tok text] (render/color-of theme (if deleted? :attachment-deleted-text :attachment-text) :default)
        [info-tok info] (render/color-of theme :attachment-info-text :default)
        icon-size (- height 16)
        icon-color (model/mime-info (:mime-type attachment) :color)
        extension (some-> (model/extension attachment) str/upper-case)
        clip-id (str "clip-path-" id)
        mask-id (str "overflow-mask-" id)
        inner {:x 1 :y 1 :width (- width 2) :height (- height 2)}
        fade-x (+ 1 (- (:width inner) 16))
        pad (- (/ (- icon-size 20) 2))
        icon-view (str pad " " pad " " icon-size " " icon-size)]
    [:g {:transform (str "translate(" x " " y ")")}
     [:g
      [:clipPath {:id clip-id} [:rect (assoc inner :rx 4 :ry 4)]]
      [:rect {:x 0 :y 0 :width width :height height :rx 4 :ry 4
              :data-fill bg-tok :fill bg :data-stroke border-tok :stroke border}]
      [:g {:clip-path (str "url(#" clip-id ")")}
       [:g
        [:g {:transform "translate(8 8)"}
         [:rect {:width icon-size :height icon-size :rx 2 :ry 2 :fill icon-color}]
         (into [:svg {:width icon-size :height icon-size :view-box icon-view :fill "none"
                      :preserve-aspect-ratio "xMidYMid slice"}]
               (concat
                (for [d icon-paths]
                  [:path {:opacity "0.5" :d d :stroke "#FFFFFF" :stroke-width 2 :stroke-linecap "round"}])
                [[:text {:x 10 :y 14 :font-size 10 :text-anchor :middle :font-weight :bold :font-family font-family
                         :fill "#FFFFFF" :class "always-visible"}
                  extension]]))]
        [:g {:font-size 16 :font-family font-family :transform (str "translate(" (+ icon-size 16) " 14)")}
         [:text {:y 10 :data-fill text-tok :fill text} (model/display-name attachment)]
         [:text {:font-size 12 :y 28 :class "always-visible" :data-fill info-tok :fill info}
          (model/info-text attachment)]]]]
      [:g
       (into [:linearGradient {:id mask-id :gradientUnits "userSpaceOnUse" :x1 fade-x :x2 (+ fade-x 16) :y1 1 :y2 1}]
             (for [[offset opacity] [[0 0.1] [0.5 0.75] [0.75 1]]]
               [:stop {:offset offset :stop-opacity opacity :data-stop-color bg-tok :stop-color bg}]))
       [:rect {:x fade-x :y 1 :width 16 :height (:height inner) :rx 4 :ry 4 :fill (str "url(#" mask-id ")")}]]
      nil]]))

(defn- card-text-rect
  "Where the name sits. Original: the content rect of the card (mL)."
  [{:keys [x y width]}]
  {:x (+ x 10) :y (+ y 4) :width (- width 20) :height 24})

(def ^:private caption-gap
  "Between a picture and its caption; the caption's sides are 10 in. Original: mL of an image (top 4)."
  4)

(defn- caption-of
  "A picture's caption, centered under it: {:gfx :text-rect :text-anchor :outline-path}, or
  nil without text. Its width is the picture's less 10 on each side; the outline (what a
  click hits) is the picture and the caption's box. Original: the :attachment render of an
  image with content (O6c's rect, JUe)."
  [object theme]
  (when (render/has-text? object)
    (let [{:keys [x y width height]} (get-in object [:data :rect])
          px (get render/text-font-sizes (get-in object [:data :style :font-size] :m) 18)
          text-w (max 0 (- width 20))
          laid-out (render/lay-out object px text-w)
          text-h (reduce + 0 (map :height (mapcat :lines laid-out)))
          bottom (+ y height)
          text-rect {:x (+ x 10) :y (+ bottom caption-gap) :width text-w :height text-h}
          right (+ x width)
          text-bottom (+ (:y text-rect) text-h)
          text-col (render/text-colors theme :default (render/color-of theme :text :default))]
      {:gfx (render/text-gfx laid-out (:y text-rect) px
                             (fn [{w :width}] (+ (:x text-rect) (/ (- text-w w) 2)))
                             text-col)
       :text-rect text-rect
       :text-anchor {:x (+ x (/ width 2)) :y bottom}
       :outline-path (paper/path [[x y] [right y] [right (+ bottom caption-gap)] [(- right 10) (+ bottom caption-gap)]
                                  [(- right 10) text-bottom] [(+ x 10) text-bottom] [(+ x 10) (+ bottom caption-gap)]
                                  [x (+ bottom caption-gap)]]
                                 true)})))

(defmethod render/render-object :attachment [object {:keys [theme]}]
  (let [rect (get-in object [:data :rect])]
    (if (model/media? object)
      ;; A picture; until it has an address there is nothing to draw.
      (let [url (picture-url object)
            caption (caption-of object theme)]
        (-> object
            (assoc-in [:data :gfx] (if (and url (pos? (:width rect)) (pos? (:height rect)))
                                     (picture-gfx object url theme (:gfx caption))
                                     [:g nil nil nil]))
            (update :data merge {:text-anchor (:text-anchor caption) :text-rect (:text-rect caption)
                                 :hitboxes nil :ref-item-deps nil})
            (update :data (fn [d] (if caption (assoc d :outline-path (:outline-path caption)) (dissoc d :outline-path))))))
      (-> object
          (assoc-in [:data :gfx] (card-gfx object theme))
          (assoc-in [:data :text-rect] (card-text-rect rect))))))
