(ns board.link.object
  "Link objects: a web page's favicon beside its address. Original: the :link
  object type (board.link.model, main.js:443601-443620, 258593, 211790-211990)
  and its renderer (pZe/oZe/gZe/jZe/dZe, main.js:240590-240790).
  The page's title comes from the server's link.enrich (IZe; docs/SERVER.md),
  which the editor's link menu uses; a link object here still shows its
  address and the fallback icon, and embeds (video providers) are not
  ported. With a server, a new link asks link.enrich (board.link.state/enrich)
  for the page's title and icon, kept in the object (:enrich-title,
  :icon-url, data URIs) and shown instead of the address and fallback icon.
  The page's picture (:enrich-image, og:image) is kept too; the card
  that shows it (nZe) is a card (280 wide: the picture over the icon and the
  title). Data URIs that are too long, or not pictures, are ignored.
  A link can have a text of its own (the bar's Add text), shown instead of its address."
  (:require [board.object.render :as render]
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
  "Whether the link goes to an address (a web page or an email), not to an
  item. Original: HEc."
  [object]
  (contains? #{:web :mailto} (link-type object)))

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

(defn- image-of [object] (safe-data-uri (get-in object [:data :enrich-image]) max-image-chars))

(defn card?
  "Whether the link is a card with the page's picture. Original: BEc (a link's thumbnail)."
  [object]
  (some? (image-of object)))

(def card-width "The width of a link card, which shows the page's picture. Original: nZe." 280)
(def ^:private card-image-height 147)
(def ^:private card-footer-height 44)
(def ^:private card-height (+ card-image-height card-footer-height))

(defn- fit-text
  "`text` cut with an ellipsis to fit `avail` pixels at the link's font size."
  [text avail]
  (loop [t text]
    (let [w (layout/text-width (layout/lay-out-block [t] font-size nil))]
      (if (or (<= w avail) (<= (count t) 1))
        t
        (recur (str (str/trimr (subs (str/replace t #"…$" "") 0 (max 1 (- (count (str/replace t #"…$" "")) 2)))) "…"))))))

(defn- card-gfx
  "A link with the page's picture: the picture over a footer with the icon and
  the title, as a card. Original: nZe."
  [object image theme]
  (let [{:keys [x y]} (get-in object [:data :rect])
        id (str (:item-id object))
        clip-id (str "link-card-" id)
        [bg-tok bg] [(token/token-str :attachment-bg :default) (token/token->csscol :attachment-bg :default theme :light)]
        [border-tok border] [(token/token-str :attachment-border :default) (token/token->csscol :attachment-border :default theme :light)]
        color (get-in object [:data :style :color] :default)
        tok (token/token-str :text-col color)
        col (token/token->csscol :text-col color theme :light)
        text-x (+ x 12 icon-size 10)
        title (fit-text (display-text object) (- card-width 24 icon-size 10))
        baseline (+ y card-image-height (/ (- card-footer-height (layout/line-height font-size)) 2)
                    (layout/baseline font-size))]
    [:g
     [:clipPath {:id clip-id} [:rect {:x x :y y :width card-width :height card-height :rx 8 :ry 8}]]
     [:rect {:x x :y y :width card-width :height card-height :rx 8 :ry 8
             :data-fill bg-tok :fill bg :data-stroke border-tok :stroke border}]
     [:g {:clip-path (str "url(#" clip-id ")")}
      [:image {:class "p" :x x :y y :width card-width :height card-image-height :xlink-href image
               :preserve-aspect-ratio "xMidYMid slice"}]]
     [:image {:class "i" :x (+ x 12) :y (+ y card-image-height (/ (- card-footer-height icon-size) 2))
              :width icon-size :height icon-size :xlink-href (icon-of object)}]
     [:a {:class "_link" :xlink-href (url object) :target "_blank" :rel "noopener noreferrer" :cursor :pointer}
      [:text {:data-fill tok :fill col}
       [:tspan {:x text-x :y baseline :font-family layout/font-family :font-size font-size
                :font-style :normal :font-weight :normal}
        title]]]]))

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

(declare render-line-link)

(defmethod render/render-object :link [object {:keys [theme] :as context}]
  (if-let [image (image-of object)]
    (let [{:keys [x y]} (get-in object [:data :rect])
          rect {:x x :y y :width card-width :height card-height}]
      (-> object
          (assoc-in [:data :rect] rect)
          (assoc-in [:data :text-anchor] {:x (+ x 12 icon-size) :y (+ y card-image-height (/ card-footer-height 2))})
          (assoc-in [:data :text-rect] {:x (+ x 12 icon-size 10) :y (+ y card-image-height 10)
                                        :width (- card-width 24 icon-size 10) :height (- card-footer-height 20)})
          (assoc-in [:data :outline-rect] rect)
          (update-in [:data :style] #(merge {:text-align :left :vertical-align :center} %))
          (assoc-in [:data :gfx] (card-gfx object image theme))))
    (render-line-link object context)))

(defn- render-line-link [object {:keys [theme]}]
  (let [{:keys [x y]} (get-in object [:data :rect])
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
