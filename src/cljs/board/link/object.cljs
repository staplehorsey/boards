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
  The page's picture (:enrich-image, og:image) is kept too, but the card
  that shows it (nZe) is not ported.
  TODO(port): the card with the page's picture (nZe)."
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

(defn- link-gfx
  "The icon and the address in a link to the address. Original: gZe/jZe."
  [object text-x line-top text-width text-col]
  (let [{:keys [x y]} (get-in object [:data :rect])
        base (layout/baseline font-size)
        lh (layout/line-height font-size)
        [tok col] text-col
        baseline (+ line-top base)
        text (display-text object)]
    [:g
     [:image {:class "i" :x x :y y :width icon-size :height icon-size :xlink-href (or (not-empty (get-in object [:data :icon-url])) (origin-url fallback-icon))}]
     [:a {:class "_link" :xlink-href (url object) :target "_blank" :rel "noopener noreferrer" :cursor :pointer
          :text-decoration nil}
      [:g.content
       [:g [:g [:g [:g nil
                    [:g [:rect {:class :underline :x text-x :y (+ line-top lh -2) :width text-width :height 2
                                :data-fill (str tok "/0.3") :fill (color/with-alpha col 0.3) :hover-props {}}]]
                    [:text {:hover-props {} :data-fill tok :fill col}
                     [:tspan {:x text-x :y baseline :font-family layout/font-family :font-size font-size
                              :font-style :normal :font-weight :normal}
                      text]]]]]]]]]))

(defmethod render/render-object :link [object {:keys [theme]}]
  (let [{:keys [x y]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :default)
        text (display-text object)
        lines (layout/lay-out-block [text] font-size nil)
        exact (reduce max 0 (map :width lines))
        width (layout/text-width lines)
        lh (layout/line-height font-size)
        icon {:x x :y y :width icon-size :height icon-size}
        anchor {:x (+ x icon-size) :y (+ y (/ icon-size 2))}
        text-x (+ (:x anchor) text-gap)
        line-top (- (:y anchor) (/ lh 2))
        text-rect {:x text-x :y line-top :width width :height lh}
        tok (token/token-str :text-col color)
        col (token/token->csscol :text-col color theme :light)]
    (-> object
        (assoc-in [:data :rect] icon)
        (assoc-in [:data :text-anchor] anchor)
        (assoc-in [:data :text-rect] text-rect)
        (assoc-in [:data :outline-rect] {:x x :y y :width (- (+ text-x width) x) :height (max icon-size lh)})
        (update-in [:data :style] #(merge {:text-align :left :vertical-align :center} %))
        (assoc-in [:data :gfx] (link-gfx object text-x line-top exact [tok col])))))

(defn open!
  "Opens the link's address in another tab, an email in the mail app.
  Original: DAh (with Lr)."
  [object]
  (let [href (url object)]
    (if (str/starts-with? (str href) "mailto:")
      (set! (.-location js/window) href)
      (try (js/window.open (normalize-url href) "_blank" "noopener,noreferrer")
           (catch :default e (js/console.warn "Cannot open URL" href e))))))
