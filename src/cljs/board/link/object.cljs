(ns board.link.object
  "Link objects: a web page's favicon beside its address. Original: the :link
  object type (board.link.model, main.js:443601-443620, 258593, 211790-211990)
  and its renderer (pZe/oZe/gZe/jZe/dZe, main.js:240590-240790).
  The page's title comes from the server's link.enrich (IZe; docs/SERVER.md),
  which the editor's link menu uses; a link object here still shows its
  address and the fallback icon. With a server, a new link asks link.enrich
  (board.link.state/enrich) for the page's title and icon, kept in the object
  (:enrich-title, :icon-url, data URIs) and shown instead of the address and
  fallback icon. The page's picture (:enrich-image, og:image, or a snapshot of
  the page) is kept too; a link with one is a card (nZe): the picture, as big
  as its :size, in a frame with the title under it. A link to a video of
  YouTube, Vimeo or Loom (board.link.embed) has the video's size and a play
  button (board.link.canvas) which plays it in the card. Data URIs that are
  too long, or not pictures, are ignored.
  A link can have a text of its own (the bar's Add text), shown instead of its address."
  (:require [board.link.embed :as embed]
            [board.object.play-button :as play]
            [board.object.render :as render]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [red.color :as color]
            [theme.model.token :as token]))

(def icon-size
  "The size of a link's icon, which is its rect. Original: nL."
  24)

(def ^:private text-gap
  "The room between the icon and the address."
  10)

(def ^:private font-size 18)

(def ^:private fallback-icon "s/images/link-fallback_67fd453d153e0737675e2cfd794eb8b2.svg")

(defn link-type
  "Original: zJ."
  [object]
  (get-in object [:data :link-type]))

(defn web-link?
  "Whether the link goes to an address (a web page, an email or a video), not
  to an item. Original: HEc."
  [object]
  (let [t (link-type object)]
    (or (contains? #{:web :mailto} t) (some? (embed/provider-name t)))))

(defn url [object] (get-in object [:data :url]))

(defn normalize-url
  "The address as the link keeps it: with a scheme, mailto: for an email.
  Original: TZa."
  [s]
  (when s
    (let [t (str/trim s)
          low (str/lower-case t)]
      (cond
        (or (str/starts-with? low "http://") (str/starts-with? low "https://")) s
        (str/starts-with? low "http:") (str "http://" (subs s 5))
        (str/starts-with? low "https:") (str "https://" (subs s 6))
        (str/starts-with? low "://") (str "http" s)
        (str/starts-with? low "mailto:") s
        (re-matches #"[^\s@]+@[^\s@]+\.[^\s@]+" t) (str "mailto:" s)
        (str/starts-with? low "javascript:") "#"
        (str/starts-with? low "/") s
        :else (str "http://" s)))))

(defn address?
  "Whether `s` reads as an address to link to: a web or mail address, or text
  that looks like a domain. Original: aNg."
  [s]
  (boolean
   (and (not (str/blank? s))
        (or (re-matches #"(?i)(https?|mailto):\S+" (str/trim s))
            (re-matches #"[a-zA-Z0-9-\.]+\.[a-zA-Z]{2,}(\?|/)?[^\s-]*" s)))))

(defn display-text
  "What a link without a title shows: its address without the scheme.
  Original: dZe."
  [object]
  (cond
    (not-empty (get-in object [:data :enrich-title])) (get-in object [:data :enrich-title])
    (web-link? object)
    (reduce (fn [s prefix] (if (str/starts-with? s prefix) (subs s (count prefix)) s))
            (url object) ["https://" "http://" "mailto:"])
    :else "untitled"))

(defn- origin-url [path] (str (.-origin js/location) "/" path))

(def max-icon-chars "The longest data URI kept for a page's icon (a 64 KB file, as base64)." 90000)
(def max-image-chars "The longest data URI kept for a page's picture (400 KB, as base64)." 540000)

(defn safe-data-uri
  "`s` if it is a picture as a data URI (png, jpeg, gif, webp or ico) of at
  most `max-chars` characters, else nil: what the server sent, or another
  client wrote, is not trusted to be small or to be a picture."
  [s max-chars]
  (when (and (string? s) (<= (count s) max-chars)
             (re-find #"^data:image/(png|jpeg|gif|webp|x-icon|vnd\.microsoft\.icon);base64,[A-Za-z0-9+/=]+$" s))
    s))

(defn- icon-of [object]
  (or (safe-data-uri (get-in object [:data :icon-url]) max-icon-chars) (origin-url fallback-icon)))

(def max-snapshot-chars "The longest data URI kept for a page's snapshot (600 KB, as base64)." 820000)

(defn- image-of
  [object]
  (safe-data-uri (get-in object [:data :enrich-image])
                 (if (get-in object [:data :snapshot]) max-snapshot-chars max-image-chars)))

(def ^:private card-pad
  "The frame round a card's picture. Original: kZe."
  8)

(def default-picture
  "The size of a card's picture before it has one of its own."
  {:width 264 :height 147})

(def ^:private min-card-width 120)

(defn picture-size
  "The natural size of the card's picture, which its shape follows. Original: t7b."
  [object]
  (let [{:keys [width height] :as size} (get-in object [:data :size])]
    (if (and (number? width) (number? height) (pos? width) (pos? height)) size default-picture)))

(defn card?
  "Whether the link is a card: it has a picture to show, or a video to play. Original: BEc (a link's
  thumbnail) and tZe's video branch."
  [object]
  (or (some? (image-of object))
      (embed/playable-url? (get-in object [:data :play-url]))))

(defn resizable?
  "Whether the link can be resized (always at its shape): a card of a picture, or of a board's
  thumbnail. Original: XEc."
  [object]
  (boolean (or (card? object) (get-in object [:data :thumbnail-url]))))

(defn embed-url
  "The address of the player the card plays its video in, without its scheme, or nil."
  [object]
  (get-in object [:data :play-url]))

(defn playable?
  "Whether the card has a video to play (it needs its picture, which is what the play button is on)."
  [object]
  (boolean (and (card? object) (embed/playable-url? (embed-url object)))))

(defn play-button
  "Where the card's play button is. Original: g8b."
  [object]
  (play/rect object))

(defn- fit-text
  "`text` cut with an ellipsis to fit `avail` pixels at the link's font size."
  [text avail]
  (loop [t text]
    (let [w (layout/text-width (layout/lay-out-block [t] font-size nil))]
      (if (or (<= w avail) (<= (count t) 1))
        t
        (recur (str (str/trimr (subs (str/replace t #"…$" "") 0 (max 1 (- (count (str/replace t #"…$" "")) 2)))) "…"))))))

(defn card-layout
  "Where the parts of the card are: its rect (the frame and the picture in it), the picture's rect and the
  text's, which hangs under the frame, centered in the card's width. A card keeps the width it has
  (resized), else its picture's width and the frame; the picture's shape follows :size.
  Original: nZe with lZe."
  [object]
  (let [{:keys [x y width]} (get-in object [:data :rect])
        {pw :width ph :height} (picture-size object)
        w (if (and (number? width) (>= width min-card-width)) width (+ pw (* 2 card-pad)))
        iw (- w (* 2 card-pad))
        ih (js/Math.round (* iw (/ ph pw)))
        own? (render/has-text? object)
        laid-out (when own? (render/lay-out object font-size (- w 20)))
        lines (if own? (mapcat :lines laid-out) (layout/lay-out-block [(display-text object)] font-size (- w 20)))
        text-w (layout/text-width lines)
        th (max (layout/line-height font-size) (layout/lines-height lines))
        bottom (+ y card-pad ih card-pad)]
    {:rect {:x x :y y :width w :height (+ card-pad ih card-pad)}
     :picture {:x (+ x card-pad) :y (+ y card-pad) :width iw :height ih}
     :content {:x x :y (+ y card-pad ih 4) :width w :height 0}
     :text {:x (+ x (/ (- w text-w) 2)) :y bottom :width text-w :height th}
     :lines lines
     :laid-out laid-out}))

(defn- card-gfx
  "A link with a picture (or a video): the picture in a frame, with the title (or the link's own text, or
  its address) under it. Original: nZe."
  [object image theme {:keys [rect picture text laid-out lines]}]
  (let [{:keys [x y width height]} rect
        id (str (:item-id object))
        clip-id (str "link-card-" id)
        [bg-tok bg] [(token/token-str :link-card-bg :default) (token/token->csscol :link-card-bg :default theme :light)]
        [div-tok div] [(token/token-str :link-card-divider :default) (token/token->csscol :link-card-divider :default theme :light)]
        color (get-in object [:data :style :color] :default)
        tok (token/token-str :text-col color)
        col (token/token->csscol :text-col color theme :light)
        lh (layout/line-height font-size)
        centre (+ x (/ width 2))]
    [:g
     [:clipPath {:id clip-id} [:rect picture]]
     [:rect {:x x :y y :width width :height height :rx 3 :ry 3 :data-fill bg-tok :fill bg
             :data-stroke div-tok :stroke div :stroke-width 1}]
     (when image
       [:g {:clip-path (str "url(#" clip-id ")")}
        [:image (assoc picture :class "p" :xlink-href image :preserve-aspect-ratio "xMidYMid slice")]])
     [:a {:class "_link" :xlink-href (url object) :target "_blank" :rel "noopener noreferrer" :cursor :pointer}
      (if laid-out
        (render/text-gfx laid-out (:y text) font-size (fn [{:keys [width]}] (- centre (/ width 2))) [tok col])
        [:text {:data-fill tok :fill col}
         (map-indexed (fn [i line]
                        [:tspan {:key i :x (- centre (/ (:width line) 2)) :y (+ (:y text) (* i lh) (layout/baseline font-size))
                                 :font-family layout/font-family :font-size font-size
                                 :font-style :normal :font-weight :normal}
                         (apply str (map :text (:runs line)))])
                      lines)])]]))

(defn- link-gfx
  "The icon and the text (the address, or the link's own text) of a link to the
  address. Original: gZe/jZe."
  [object text-x line-top text-width text-col laid-out text-height]
  (let [{:keys [x y]} (get-in object [:data :rect])
        base (layout/baseline font-size)
        lh (layout/line-height font-size)
        [tok col] text-col
        baseline (+ line-top base)
        underline [:g [:rect {:class :underline :x text-x :y (+ line-top text-height -2) :width text-width :height 2
                              :data-fill (str tok "/0.3") :fill (color/with-alpha col 0.3) :hover-props {}}]]]
    [:g
     [:image {:class "i" :x x :y y :width icon-size :height icon-size :xlink-href (icon-of object)}]
     [:a {:class "_link" :xlink-href (url object) :target "_blank" :rel "noopener noreferrer" :cursor :pointer
          :text-decoration nil}
      (if laid-out
        ;; The link's own text.
        [:g.content underline (render/text-gfx laid-out line-top font-size (constantly text-x) [tok col])]
        [:g.content
         [:g [:g [:g [:g nil
                      underline
                      [:text {:hover-props {} :data-fill tok :fill col}
                       [:tspan {:x text-x :y baseline :font-family layout/font-family :font-size font-size
                                :font-style :normal :font-weight :normal}
                        (display-text object)]]]]]]])]]))

(declare render-line-link render-web-link)

(defn- with-embed
  "The link as an embed, if its address is a video: it takes the video's size and the player's
  address, and its type is the provider's. Original: tZe's WEc branch."
  [object]
  (if-let [{:keys [type play-url size]} (when (web-link? object) (embed/video-embed (url object)))]
    (update object :data assoc :link-type type :play-url play-url :size size :lock-aspect true)
    (cond-> object
      (embed/provider-name (link-type object)) (update :data assoc :link-type :web)
      true (update :data dissoc :play-url))))

;; ---------------------------------------------------------------------------
;; A link to a board: its title above its thumbnail

(def ^:private board-padding
  "Room round the title of a link to a board: the icon on its left. Original: KYe."
  {:left 42 :top 9 :right 10 :bottom 9})

(def ^:private board-thumbnail
  "The shape of the picture of a board. Original: YYe."
  {:width 300 :height 157})

(def ^:private board-icon-size 18)

(def ^:private board-grid 12)

(defn board-link?
  "Whether the link is to a board (or is where one will be): a card of its title and thumbnail.
  Original: TEc."
  [object]
  (contains? #{:boards :boards-placeholder} (link-type object)))

(defn- round-up [h step] (let [r (mod h step)] (if (pos? r) (+ (- h r) step) h)))

(defn board-card-layout
  "Where the parts of the link to a board are: the card's rect (as wide as it was made, 302 to begin
  with, as high as its picture and the title over it need, in whole grid steps), the title's rect and the
  rect of the title's room. Original: bZe with JPc and aZe."
  [object]
  (let [{:keys [x y width]} (get-in object [:data :rect])
        {:keys [left top right bottom]} board-padding
        w (max (+ 44 left right) (if (get-in object [:data :tsized]) width (+ (:width board-thumbnail) 2)))
        picture-h (js/Math.floor (* (- w 2) (/ (:height board-thumbnail) (:width board-thumbnail))))
        base (+ picture-h 1)
        own? (render/has-text? object)
        avail (- w left right)
        laid-out (when own? (render/lay-out object font-size avail))
        lines (if own? (mapcat :lines laid-out) (layout/lay-out-block [(display-text object)] font-size avail))
        lh (layout/line-height font-size)
        text-h (if own? (max lh (layout/lines-height lines)) lh)
        text-w (layout/text-width lines)
        height (round-up (+ base top text-h bottom) board-grid)]
    {:rect {:x x :y y :width w :height height}
     :content-rect {:x x :y y :width w :height (- height base)}
     :text {:x (+ x left) :y (+ y top) :width text-w :height text-h}
     :header-bottom (+ y top text-h bottom)
     :laid-out laid-out
     :lines lines}))

(defn- board-card-gfx
  "A link to a board: the card with its title in a bar over the thumbnail, the item's icon on the bar's
  left and a border. Original: WYe with cZe and QYe."
  [object theme {:keys [rect text header-bottom laid-out lines]}]
  (let [{:keys [x y width height]} rect
        id (str (:item-id object))
        [canvas-tok canvas] (render/color-of theme :canvas :default)
        [bg-tok bg] (render/color-of theme :link-card-bg :default)
        [div-tok div] (render/color-of theme :link-card-divider :default)
        [border-tok border] (render/color-of theme :link-card-border :default)
        color (get-in object [:data :color] :default)
        [tok col] (render/color-of theme :text-col (get-in object [:data :style :color] :default))
        thumb (get-in object [:data :thumbnail-url])
        icon-name (get-in object [:data :icon-name])
        match (when icon-name (render/match-icon icon-name board-icon-size :fill))
        picture {:x (+ x 1) :y header-bottom :width (- width 2) :height (- (+ y height) 1 header-bottom)}
        ratio (/ (:width board-thumbnail) (:height board-thumbnail))
        cover (if (< (/ (:width picture) (:height picture)) ratio)
                {:width (js/Math.round (* (:height picture) ratio)) :height (:height picture)}
                {:width (:width picture) :height (js/Math.round (/ (:width picture) ratio))})
        baseline (+ (:y text) (layout/baseline font-size))]
    [:g
     [:rect {:x x :y y :width width :height height :rx 3 :ry 3 :data-fill canvas-tok :fill canvas}]
     (when (and thumb (pos? (:height picture)))
       [:g
        [:clipPath {:id (str "board-card-" id)} [:rect picture]]
        [:g {:clip-path (str "url(#board-card-" id ")")}
         [:image (merge {:x (:x picture) :y (:y picture) :xlink-href thumb} cover)]]])
     [:a {:class "_link" :xlink-href (url object) :target "_blank" :rel "noopener noreferrer" :cursor :pointer}
      [:rect {:x x :y y :width width :height (- header-bottom y) :rx 3 :ry 3 :data-fill bg-tok :fill bg}]
      [:line {:x1 x :y1 (- header-bottom 0.5) :x2 (+ x width) :y2 (- header-bottom 0.5) :stroke-width 1
              :data-stroke div-tok :stroke div}]
      (when match
        (render/icon-gfx match {:x (+ x 12) :y (+ y 9 (/ (- 24 board-icon-size) 2)) :size board-icon-size
                                :id (:item-id object) :color (render/color-of theme :text-col color)}))
      [:rect {:class :underline :x (:x text) :y (+ (:y text) (:height text) -2) :width (layout/text-width lines) :height 2
              :data-fill (str tok "/0.3") :fill (color/with-alpha col 0.3) :hover-props {}}]
      (if laid-out
        (render/text-gfx laid-out (:y text) font-size (constantly (:x text)) [tok col])
        [:text {:data-fill tok :fill col}
         [:tspan {:x (:x text) :y baseline :font-family layout/font-family :font-size font-size
                  :font-style :normal :font-weight :normal}
          (display-text object)]])]
     [:rect {:x (+ x 0.5) :y (+ y 0.5) :width (- width 1) :height (- height 1) :rx 3 :ry 3 :fill :none :stroke-width 1
             :data-stroke border-tok :stroke border}]]))

(defn- render-board-link [object {:keys [theme]}]
  (let [{:keys [rect content-rect text] :as layout} (board-card-layout object)]
    (-> object
        (update :data dissoc :text-anchor :outline-rect)
        (update :data assoc :tsized true :rect rect :content-rect content-rect :text-rect text)
        (update-in [:data :style] #(merge % {:vertical-align :top :text-align :left}))
        (assoc-in [:data :gfx] (board-card-gfx object theme layout)))))

(defmethod render/render-object :link [object {:keys [theme] :as context}]
  (if (board-link? object)
    (render-board-link object context)
    (render-web-link object context)))

(defn- render-web-link [object {:keys [theme] :as context}]
  (let [object (with-embed object)]
    (if (card? object)
      (let [{:keys [rect text content] :as layout} (card-layout object)
            image (image-of object)]
        (-> object
            (assoc-in [:data :rect] rect)
            (update :data dissoc :text-anchor :outline-rect)
            (assoc-in [:data :text-rect] text)
            (assoc-in [:data :content-rect] content)
            (assoc-in [:data :lock-aspect] true)
            (update-in [:data :style] #(merge {:text-align :center :vertical-align :top} %))
            (assoc-in [:data :gfx] (card-gfx object image theme layout))))
      (render-line-link object context))))

(defn- render-line-link [object {:keys [theme]}]
  (let [object (update-in object [:data :rect] #(merge % {:width icon-size :height icon-size}))
        {:keys [x y]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :default)
        ;; A link with a text of its own shows it instead of its address.
        own? (render/has-text? object)
        laid-out (when own? (render/lay-out object font-size nil))
        text (display-text object)
        lines (if own? (mapcat :lines laid-out) (layout/lay-out-block [text] font-size nil))
        exact (reduce max 0 (map :width lines))
        width (layout/text-width lines)
        lh (layout/line-height font-size)
        text-h (if own? (max lh (layout/lines-height lines)) lh)
        icon {:x x :y y :width icon-size :height icon-size}
        anchor {:x (+ x icon-size) :y (+ y (/ icon-size 2))}
        text-x (+ (:x anchor) text-gap)
        line-top (- (:y anchor) (/ lh 2))
        text-rect {:x text-x :y line-top :width width :height text-h}
        tok (token/token-str :text-col color)
        col (token/token->csscol :text-col color theme :light)
        local {:x (- text-x x) :y (- line-top y) :width width :height text-h}]
    (-> object
        (assoc-in [:data :rect] icon)
        (assoc-in [:data :text-anchor] anchor)
        (assoc-in [:data :text-rect] text-rect)
        (assoc-in [:data :outline-rect] {:x x :y y :width (- (+ text-x width) x) :height (max icon-size (+ (- line-top y) text-h))})
        (update-in [:data :style] #(merge {:text-align :left :vertical-align :center} %))
        (cond-> own? (update-in [:data :content]
                                (fn [content]
                                  (reduce (fn [content {:keys [id]}] (update content id assoc :rect local :text-rect local))
                                          content (filter (comp seq :lines) laid-out)))))
        (assoc-in [:data :gfx] (link-gfx object text-x line-top exact [tok col] laid-out text-h)))))

(defn open!
  "Opens the link's address in another tab, an email in the mail app.
  Original: DAh (with Lr)."
  [object]
  (let [href (url object)]
    (if (str/starts-with? (str href) "mailto:")
      (set! (.-location js/window) href)
      (try (js/window.open (normalize-url href) "_blank" "noopener,noreferrer")
           (catch :default e (js/console.warn "Cannot open URL" href e))))))
