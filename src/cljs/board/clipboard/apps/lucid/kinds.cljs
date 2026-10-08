(ns board.clipboard.apps.lucid.kinds
  "The kinds of block of Lucidchart that are made of something other than a plain shape: code, dividers,
  videos, pictures and emoji, freehand drawings and callouts. Each makes {:object :angle} (and :parts,
  the objects that go with it) of the block it is given, as the original's builder of the kind does.
  Original: JQf, mSf with HMf, VQf with RQf, bQf with Jzf, jQf with hQf, xQf and the callout of kSf
  (main.js:262256-263272)."
  (:require [board.clipboard.apps.annotation :as annotation]
            [board.clipboard.apps.build :as build]
            [board.clipboard.apps.lucid.common :as common]
            [board.clipboard.apps.lucid.icon-data :as icon-data]
            [board.clipboard.apps.lucid.icons :as icons]
            [board.clipboard.apps.lucid.geometry :as geometry]
            [board.clipboard.apps.lucid.read :as read]
            [board.clipboard.apps.lucid.text :as text]
            [board.clipboard.apps.objects :as objects]
            [board.clipboard.apps.palette :as palette]
            [board.link.embed :as embed]
            [board.movable.state.add :as movable-add]
            [clojure.string :as str]
            [geom.paper :as paper]
            [geom.rect :as rect]))

(defn- rounded
  "`r`, a number, to 6 decimals."
  [v]
  (/ (js/Math.round (* v 1e6)) 1e6))

;; ---------------------------------------------------------------------------
;; Code

(defn code-object
  "A code object for the code block `n`: its text in its language, with line numbers unless it says not.
  Original: JQf."
  [db file-id {:keys [rect props]}]
  (let [t (get-in props [:Text :t])
        t (if (string? t) t "")]
    (when (> (count t) 100000) (read/reject! :too-large))
    {:object (-> (objects/code-object db file-id t (build/code-syntax (:CodeLanguage props)))
                 (build/placed rect 0)
                 (cond-> (false? (:CodeLineNumbers props)) (update :data dissoc :line-numbers?)))
     :angle 0}))

;; ---------------------------------------------------------------------------
;; Dividers

(defn- rotated
  "Where (`kx`, `ky`) of the rect of block `n` lies as fractions of its size, turned by its (raw) angle
  about its center, to 6 decimals. Original: IPf with xk."
  [{:keys [rect angle]} kx ky]
  (let [{:keys [x y width height]} rect
        dx (* (- kx 0.5) width) dy (* (- ky 0.5) height)
        a (* (/ js/Math.PI 180) angle)
        c (js/Math.cos a) s (js/Math.sin a)]
    {:x (rounded (+ x (/ width 2) (- (* c dx) (* s dy)))) :y (rounded (+ y (/ height 2) (* s dx) (* c dy)))}))

(defn- relative
  "Where `p` lies in `r` as fractions of its size (0 where it has none). Original: AYa."
  [p {:keys [x y width height]}]
  {:rx (if (zero? width) 0 (/ (- (:x p) x) width)) :ry (if (zero? height) 0 (/ (- (:y p) y) height))})

(defn- normalized
  "`r` with its negative sides turned round. Original: kZa."
  [{:keys [x y width height] :as r}]
  (cond-> r
    (neg? width) (assoc :x (+ x width) :width (- width))
    (neg? height) (assoc :y (+ y height) :height (- height))))

(defn line-object
  "A divider (a line) from point `from` to point `to`. Original: HMf."
  [db file-id from to]
  (let [r (normalized {:x (:x from) :y (:y from) :width (- (:x to) (:x from)) :height (- (:y to) (:y from))})]
    (-> (movable-add/new-unstyled-object db {:type :w-divider :element :divider} file-id)
        (update :data dissoc :visible?)
        (assoc-in [:data :content] nil)
        (build/placed r nil)
        (update :data dissoc :angle)
        (assoc-in [:data :from-rel] (relative from r))
        (assoc-in [:data :to-rel] (relative to r)))))

(defn divider-object
  "A divider (a line) for block `n`, along its longer side, in its line's color and dashed when it is.
  Original: mSf with HMf."
  [db file-id theme elements n]
  (let [{:keys [rect props]} n
        [a b] (if (>= (:width rect) (:height rect)) [[0 0.5] [1 0.5]] [[0.5 0] [0.5 1]])
        from (apply rotated n a)
        to (apply rotated n b)
        style (common/style-of elements props)]
    (when (and (every? #(and (rect/finite-number? (:x %)) (rect/finite-number? (:y %))) [from to]))
      (let [css (:css (common/color-of (or (:line-color style) "#3a414a")))
            key (when css (:key (palette/match theme css (:stroke palette/roles))))]
        {:object (-> (line-object db file-id from to)
                     (cond-> key (assoc-in [:data :style :color] key))
                     (cond-> (common/dashed? style) (assoc-in [:data :style :deco] :dashes)))
         :angle nil}))))

;; ---------------------------------------------------------------------------
;; Videos

(defn- video-url
  "The address of the video block `props` says, nil when it says none we know. Original: RQf."
  [{:keys [VideoId VideoSource]}]
  (when (and (string? VideoId) (re-matches #"[A-Za-z0-9_-]{1,64}" VideoId))
    (case VideoSource
      "youtube" (str "https://www.youtube.com/watch?v=" VideoId)
      "vimeo" (str "https://vimeo.com/" VideoId)
      nil)))

(defn video-object
  "A link to the video of block `n`, nil when it has none. Original: VQf."
  [db file-id {:keys [rect props]}]
  (when-let [url (video-url props)]
    (let [e (embed/video-embed url)]
      {:object (-> (build/link-object file-id url "")
                   (build/placed rect 0)
                   (update :data merge (when e {:link-type (:type e) :play-url (:play-url e) :size (:size e) :lock-aspect true})
                           {:style {:vertical-align :top :text-align :center}})
                   (update :data dissoc :angle)
                   (assoc-in [:data :angle] 0))
       :angle 0})))

;; ---------------------------------------------------------------------------
;; Pictures and emoji

(defn- image-url
  "The address of the picture `props` has for its fill. Original: bQf."
  [props]
  (let [u (or (get-in props [:ImageFillProps :url]) (get-in props [:FillColor :url]))]
    (when (and (string? u) (re-matches #"https://images\.lucid\.app/images/[0-9A-Fa-f]{8}-(?:[0-9A-Fa-f]{4}-){3}[0-9A-Fa-f]{12}/content" u)) u)))

(defn image-object
  "A shape that says Image (with a link to the picture) and the text of block `n`. Original: bQf with Jzf."
  [db file-id theme n]
  (let [{:keys [rect props angle]} (merge n (build/quarter-turned n))
        url (image-url props)
        blocks (:blocks (text/read-area (:Text props) false))
        o (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :rect} file-id)
              (update :data dissoc :ideal-size)
              (build/placed rect angle)
              (assoc-in [:data :style :color] :light-gray)
              (assoc-in [:data :style :deco] :fill)
              (update-in [:data :style] dissoc :no-fill?))
        label {:tag :p :indent 0 :leaves [(if url {:text "Image" :marks [[:a {:href url}]]} {:text "Image" :marks []})]}]
    {:object (assoc-in o [:data :content]
                       (let [content (build/blocks-content (into [label] blocks) :shape)
                             first-id (key (first (sort-by (comp :idx val) content)))]
                         (update content first-id dissoc :indent)))
     :angle angle}))

(defn- emoji-of
  "The emoji block `props` says (from the address of its picture, else its name), nil when it says none."
  [props lookup]
  (let [from-url (some (fn [k]
                         (let [u (get-in props [k :url])]
                           (when (string? u)
                             (when-let [[_ hexes] (re-find #"https://[^/?#]+/app/spark/import/emoji/svg\d*/([0-9A-Fa-f]{2,6}(?:-[0-9A-Fa-f]{2,6}){0,9})\.svg(?:\?[^#]*)?" u)]
                               (mapv #(js/parseInt % 16) (str/split hexes #"-"))))))
                       [:FillColor :ImageFillProps])
        valid? (fn [s] (when (and (string? s) (.test (js/RegExp. "^(?:\\p{RI}{2}|(?![#*\\d](?!\\uFE0F?\\u20E3))\\p{Emoji}(?:\\p{EMod}|[\\u{E0020}-\\u{E007E}]+\\u{E007F}|\\uFE0F?\\u20E3?)(?:\\u200D\\p{Emoji}(?:\\p{EMod}|[\\u{E0020}-\\u{E007E}]+\\u{E007F}|\\uFE0F?\\u20E3?))*)$" "u") s)) s))]
    (or (when (and (seq from-url) (every? #(<= 0 % 1114111) from-url))
          (valid? (apply js/String.fromCodePoint (if (and (= 1 (count from-url)) (< (first from-url) 65536)) (conj from-url 65039) from-url))))
        (when (string? (:Name props))
          (some-> (:Name props) (str/replace #"^:|:$" "") lookup valid?)))))

(defn emoji-object
  "A text of the emoji block `n` is, as big as the block is high, nil when it is none. Original: jQf with hQf."
  [db file-id n]
  (when-let [emoji (emoji-of (:props n) (or text/*emoji* (constantly nil)))]
    {:object (-> (movable-add/new-object db {:type :text} file-id)
                 (build/placed (:rect n) 0)
                 (assoc-in [:data :autosize] true)
                 (assoc-in [:data :style :text-align] :center)
                 (assoc-in [:data :style :vertical-align] :center)
                 (common/with-area {:t emoji :m [{:s 0 :e (count emoji) :n "s" :v (/ (get-in n [:rect :height]) geometry/*scale*)}]}))
     :angle 0}))

;; ---------------------------------------------------------------------------
;; Freehand drawings

(defn freehand-object
  "A freehand stroke through the points of block `n` (strokes of pairs of fractions of its rect), in its
  line's color and as wide as its line, a marker when it draws square. Original: xQf."
  [file-id theme n]
  (let [{:keys [props flip-x? flip-y? angle]} n
        point (fn [[x y]]
                (when (and (rect/finite-number? x) (rect/finite-number? y))
                  (rotated {:rect (:rect n) :angle angle} (if flip-x? (- 1 x) x) (if flip-y? (- 1 y) y))))
        strokes (loop [todo (when (sequential? (:Points props)) (:Points props)) left 10000 out []]
                  (if (and (pos? left) (seq todo))
                    (let [pts (when (sequential? (first todo)) (vec (take left (keep point (partition 2 (first todo))))))]
                      (recur (rest todo) (- left (count pts))
                             (if (and (seq pts) (every? #(and (<= (js/Math.abs (:x %)) 1e7) (<= (js/Math.abs (:y %)) 1e7)) pts))
                               (conj out (build/stroke-path pts (> (count pts) 2) false))
                               out)))
                    out))]
    (when (seq strokes)
      (let [weight (* geometry/*scale* (if (rect/finite-number? (:LineWidth props)) (:LineWidth props) 0))
            path (if (next strokes) (paper/compound strokes) (first strokes))
            style (build/pen-style weight (true? (:UseSquareLineDrawing props)))
            extent (build/stroke-extent path style)
            css (:css (common/color-of (:LineColor props)))
            key (when css (:key (palette/match theme css [:own])))]
        {:object (-> (build/pen-object file-id path style extent)
                     (build/placed extent 0)
                     (cond-> key (assoc-in [:data :style :color] key)))
         :angle 0}))))

;; ---------------------------------------------------------------------------
;; Callouts

(defn callout-object
  "An annotation for the callout block `n`. Original: the callout of kSf (Bzf, MOf, FPf, Czf)."
  [db file-id theme elements n]
  (let [{:keys [rect]} (build/quarter-turned n)
        style (common/style-of elements (:props n))]
    {:object (-> (annotation/make db file-id)
                 (build/placed rect 0)
                 (as-> o (common/fill-and-line theme o style))
                 (common/with-text (:props n))
                 annotation/finished)
     :angle 0}))

;; ---------------------------------------------------------------------------
;; Cards and milestones

(def ^:private plain-colors
  "The colors of a card's line that are not worth drawing it in. Original: cHb."
  #{:white :light-gray :silver :default})

(defn card-object
  "A shape for the card block `n`: its text at the top left, its line drawn when it has a color of its own.
  Original: eRf."
  [db file-id theme elements n]
  (let [{:keys [object angle]} (common/shape-object db file-id theme elements n true)
        style (common/style-of elements (:props n))
        fill (common/visible-color (:fill style))
        line (common/line-color style)
        key (when-not (common/same-color? line fill)
              (some->> line :css (#(palette/match theme % (:stroke palette/roles))) :key))
        key (when (and key (not (contains? plain-colors key))) key)]
    {:object (-> object
                 (cond-> key (-> (assoc-in [:data :style :color] key)
                                 (assoc-in [:data :style :deco] (if (common/dashed? style) :dashes :outline))
                                 (update-in [:data :style] dissoc :no-fill?)))
                 (assoc-in [:data :style :text-align] :left)
                 (assoc-in [:data :style :vertical-align] :top)
                 (common/with-area (text/text-area (:props n))))
     :angle angle}))

(defn milestone-object
  "A mark for the milestone block `n` with its text beside it (a part). Original: sRf."
  [db file-id theme elements n]
  (let [{:keys [rect]} (build/quarter-turned n)
        style (common/style-of elements (:props n))
        area (text/text-area (select-keys (:props n) [:MilestoneText :dateText]))]
    {:object (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :rect} file-id)
                 (update :data dissoc :ideal-size)
                 (build/placed rect 0)
                 (as-> o (common/fill-and-line theme o style)))
     :parts (when area
              [(-> (movable-add/new-object db {:type :text} file-id)
                   (build/placed (assoc rect :x (+ (:x rect) (:width rect) 4) :width 160) 0)
                   (assoc-in [:data :autosize] true)
                   (assoc-in [:data :style :text-align] :left)
                   (common/with-area area))])
     :angle 0}))

;; ---------------------------------------------------------------------------
;; Icons

(defn icon-object
  "An icon for the icon block `n`: the library's icon its class and text lead to (`idx`, see
  board.clipboard.apps.lucid.icons/index), else the app icon with the class's name; its text under it.
  Original: eQf."
  [db file-id idx n]
  (let [{:keys [class props]} n
        area (or (:Title props) (:Text props))
        plain (text/plain area)
        {:keys [icon-name cloud? label]} (icons/icon-of idx class plain)
        area (if (and (nil? plain) label) {:t label :m []} area)
        {:keys [rect angle]} (build/quarter-turned n)
        rect (if (contains? icon-data/classes class)
               (let [s (min (:width rect) (:height rect))
                     cx (+ (:x rect) (/ (:width rect) 2)) cy (+ (:y rect) (/ (:height rect) 2))]
                 {:x (- cx (/ s 2)) :y (- cy (/ s 2)) :width s :height s})
               rect)]
    {:object (-> (movable-add/new-unstyled-object db {:type :icon} file-id)
                 (assoc-in [:data :icon-name] icon-name)
                 (assoc-in [:data :content] (movable-add/block))
                 (assoc-in [:data :style] (cond cloud? {:color :silver :deco :multicolor}
                                                (= "app" icon-name) {:color :silver :deco :outline}
                                                :else {:color :default :deco :fill}))
                 (build/placed rect 0)
                 (assoc-in [:data :style :text-align] :center)
                 (common/with-area area))
     :angle 0}))

;; ---------------------------------------------------------------------------
;; Mind maps

(defn topic-object
  "A mind map node for the topic `n` of a mind map generator, with its text. Original: xRf."
  [db file-id {:keys [level side props rect]}]
  (let [text (text/plain {:t (:Text props)})]
    {:object (-> (objects/mindmap-object db file-id {:level level :side side})
                 (assoc-in [:data :content] (build/lines-content (or text "")))
                 (assoc-in [:data :rect] (rect/round-out rect))
                 (assoc-in [:data :autosize] true))
     :angle 0}))

;; ---------------------------------------------------------------------------
;; The cards of generated charts

(defn generated-card-object
  "A shape for the card `n` of an org chart or a container view: its text, in the colors of its style. Original:
  the card of ESf (ZQf)."
  [db file-id theme n]
  (let [{:keys [rect]} (build/quarter-turned n)]
    {:object (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :rect} file-id)
                 (update :data dissoc :ideal-size)
                 (build/placed rect 0)
                 (as-> o (common/fill-and-line theme o (common/style-of {} (or (:style n) {}))))
                 (common/with-area (get-in n [:props :Text])))
     :angle 0}))
