(ns common.icon
  "UI icons from the original sprite sheets.

      [icon {:icon :sidebar-open-20}]      ; the -20 suffix picks the 20px sheet

  Each sprite sheet a document uses is fetched once, its symbols get
  document-unique ids (sidebar-open-20-svg-symbolN), and the sheet is appended
  to <body>; icons then render <svg><use href=\"#…\"/></svg>.
  Original: $W.sP, $W.qld, pld, ild, gld (main.js:220931-221021, 450232)."
  (:require [clojure.string :as str]
            [reagent.core :as r]
            [red.react :as react]
            [uni.core :refer [css cx]]))

(def sprite-urls
  {12 "/s/images/sprites/icon-sprite-12_5be90c420c8be39b5f2c58e783a706f3.svg"
   16 "/s/images/sprites/icon-sprite-16_a938049c496daebaee16c3316a921c22.svg"
   20 "/s/images/sprites/icon-sprite-20_690226191c81d69ca5705bc03553b30e.svg"
   24 "/s/images/sprites/icon-sprite-24_8eb84d8529fd1a3e2a5a05e2cf4ce2e7.svg"
   40 "/s/images/sprites/icon-sprite-40_a52e38ba1ab68b6cb785e2cd1713574b.svg"})

;; {document {url id-suffix}}: sheets requested per document.
(defonce ^:private requested (atom {}))
;; {url {symbol {:dom-id :inner-html :width :height}}}
(defonce symbols (r/atom {}))
;; {document #{url}}: sheets injected per document.
(defonce ^:private injected (r/atom {}))
;; {document {url {:at ms :text text-or-nil}}}: sheets requested but not yet
;; injected, with their text once fetched.
(defonce ^:private pending (atom {}))

(def ^:private url-sizes (into {} (map (fn [[size url]] [url size])) sprite-urls))

(defn- dom-id [doc symbol url]
  (str (name symbol) "-" (get-in @requested [doc url])))

(defn- inject! [url ^js doc text]
  (let [sheet (.-firstChild (.parseFromString (js/DOMParser.) text "image/svg+xml"))
        nodes (array-seq (.getElementsByTagName sheet "symbol"))
        expected (some-> (.getAttribute sheet "data-total-symbols") (js/parseInt 10))]
    (when (and expected (not= expected (count nodes)))
      (throw (ex-info "Spritesheet truncated" {:url url :expected expected :actual (count nodes)})))
    (doseq [^js node nodes
            :let [id (.-id node) new-id (dom-id doc id url) box (.. node -viewBox -baseVal)]]
      (set! (.-id node) new-id)
      (swap! symbols assoc-in [url (keyword id)]
             {:dom-id new-id :inner-html (.-innerHTML node) :width (.-width box) :height (.-height box)}))
    (.setAttribute sheet "aria-hidden" true)
    (doto (.-style sheet) (aset "position" "absolute") (aset "width" 0) (aset "height" 0))
    (.appendChild (.-body doc) sheet)
    (swap! injected update doc (fnil conj #{}) url)))

(defn- next-sheet
  "The pending sheet to inject next: among those requested within 100ms of
  the earliest one, the smallest."
  [waiting]
  (when (seq waiting)
    (let [t0 (apply min (map (comp :at val) waiting))]
      (->> waiting (filter #(< (- (:at (val %)) t0) 100)) (sort-by (comp url-sizes key)) first))))

(defn- flush-pending!
  "Injects fetched sheets in request order. The original appends each sheet
  when its fetch finishes; sheets requested together finish smallest first,
  so this keeps the DOM order deterministic and the same as the original's."
  [doc]
  (loop []
    (let [[url {:keys [text]}] (next-sheet (get @pending doc))]
      (when (some? text)
        (swap! pending update doc dissoc url)
        (try (inject! url doc text)
             (catch :default e (js/console.error "Failed to parse symbol SVG" e)))
        (recur)))))

(defn- load-sheet!
  "Requests `url` for `doc` once."
  [url doc]
  (when-not (get-in @requested [doc url])
    (swap! requested assoc-in [doc url] (str (gensym "svg-symbol")))
    (swap! pending assoc-in [doc url] {:at (js/Date.now)})
    (-> (js/fetch url)
        (.then (fn [^js res] (if (.-ok res) (.text res) (throw (ex-info "Unable to load svg symbol spritesheet" {:url url :status (.-status res)})))))
        (.then (fn [text] (swap! pending assoc-in [doc url :text] text) (flush-pending! doc)))
        (.catch (fn [e]
                  (swap! requested update doc dissoc url)
                  (swap! pending update doc dissoc url)
                  (flush-pending! doc)
                  (js/console.error e))))))

(defn- size-of [symbol] (get-in @symbols [(:url symbol) (:symbol symbol)]))

(defn- use-symbol [{:keys [symbol url width height color] :as props}]
  (let [[doc set-doc!] (react/use-state nil)
        {w :width h :height} (get-in @symbols [url symbol])]
    (react/use-effect (fn [] (when doc (load-sheet! url doc))) #js [url doc])
    (when (and (contains? (get @injected doc) url) (not (get-in @symbols [url symbol])))
      (js/console.warn (str "Unrecognized svg symbol: " symbol)))
    [:use (merge {:href (str "#" (name symbol) "-" (get-in @requested [doc url]))
                  :ref (fn [^js el] (when el (set-doc! (.-ownerDocument el))))
                  :color color
                  :width (or width w 0)
                  :height (or height h 0)}
                 (dissoc props :width :height :color :symbol :url :tint))]))

(defn- aria-attrs [aria]
  (into {} (map (fn [[k v]] [(keyword (str "aria-" (name k))) v])) aria))

(defn- view-box [w h frame-w frame-h]
  (str/join " " [(* 0.5 (- w frame-w)) (* 0.5 (- h frame-h)) frame-w frame-h]))

(defn svg-symbol
  "An <svg> showing `symbol` from the sheet at `url`, centered in a frame."
  [{:keys [height color frame-height frame-width symbol width title style bg-shapes aria class url] :as props}]
  (let [{w :width h :height} (get-in @symbols [url symbol])
        w (or width w 0)
        h (or height h 0)
        frame-w (or frame-width w)
        frame-h (or frame-height h)]
    [:svg (merge (dissoc props :width :height :class :style :color :symbol :frame-width :frame-height :url
                         :bg-shapes :aria :hover? :tint)
                 (aria-attrs aria)
                 {:width frame-w
                  :height frame-h
                  :view-box (view-box w h frame-w frame-h)
                  :preserve-aspect-ratio "xMidYMid slice"
                  :class (cx (css :color "var(--symbol-color)") class)
                  :style (merge {"--symbol-color" color} style)
                  :fill :none
                  :stroke :none})
     (when title [:title title])
     bg-shapes
     [:f> use-symbol {:symbol symbol :width w :height h :url url}]]))

(defn- icon-size
  "[size url] from the icon name's size suffix (:add-16 -> 16)."
  [icon]
  (if-let [size (some->> (name icon) (re-find #"-(\d+)$") second js/parseInt)]
    (if-let [url (get sprite-urls size)]
      [size url]
      (js/console.error "Unrecognized icon size" icon size))
    (js/console.error "Missing icon size suffix" icon)))

(defn icon [{:keys [icon width height color] :as props}]
  (when icon
    (when-let [[size url] (icon-size icon)]
      [svg-symbol (merge (dissoc props :icon :icon-size)
                         {:symbol icon :width size :height size :url url
                          :color (or color :currentColor)
                          :frame-width (or width size) :frame-height (or height size)})])))
