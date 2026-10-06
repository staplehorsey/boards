(ns board.print.state
  "Printing the board: its objects are drawn as an SVG into the document of
  a hidden iframe, which is printed. Original: KRf with IRf (the iframe) and
  JRf (fonts, the markup, window.print), the SVG from the static board
  renderer $Qf (main.js:280044-280335).
  TODO(port): image attachments' presigned urls, and the board's view
  options (comment badges and the like) the original's renderer takes."
  (:require [app.snackbar.state]
            [board.group.state :as group]
            [board.selection.state]
            [board.object.state.transient :as transient]
            [clojure.string :as str]
            [geom.rect :as rect]
            [reagent.dom.server :as server]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defonce ^:private print-iframe (atom nil))

(def ^:private padding "Around the objects. Original: the Br 24 option of aRf." 24)

(def ^:private fonts-css "/s/css/fonts.min_0e4a678dc96c27a92828a6728183459c.css")

(defn- plain
  "Hiccup `form` fit for static markup: without the props only the canvas
  reads."
  [form]
  (cond
    (and (vector? form) (keyword? (first form)))
    (let [[tag & more] form
          attrs (when (map? (first more)) (first more))
          kids (if attrs (rest more) more)]
      (into (if attrs
              [tag (->> (dissoc attrs :hover-props :pointer-events :on-load)
                        (remove (comp nil? val))
                        (into {}))]
              [tag])
            (map plain) kids))
    (seq? form) (map plain form)
    :else form))

(defn- object-svg [object]
  (let [{:keys [gfx rgfx rect]} (:data object)]
    (cond
      gfx (plain gfx)
      rgfx [:g {:transform (str "translate(" (:x rect) " " (:y rect) ")")} (plain rgfx)])))

(defn board-svg
  "The markup of the SVG of the objects of board `board-id` (or just `ids`
  and their children) as drawn now, in their order, with `pad` around them.
  Original: $Qf."
  [db board-id & {:keys [ids pad] :or {pad padding}}]
  (let [items (get-in db [:items board-id :woc :items])
        wanted (when ids
                 (loop [todo (vec ids) seen #{}]
                   (if-let [id (peek todo)]
                     (if (seen id)
                       (recur (pop todo) seen)
                       (recur (into (pop todo) (keep #(when (= id (get-in % [:data :parent-object-id])) (:item-id %)) (vals items)))
                              (conj seen id)))
                     seen)))
        objects (->> (vals (get-in db [::transient/objects board-id]))
                     (remove :deleted)
                     (filter #(or (nil? wanted) (contains? wanted (:item-id %))))
                     (filter #(or (get-in % [:data :gfx]) (get-in % [:data :rgfx])))
                     (sort-by #(group/absolute-order items %) vindex/compare-keys))
        bounds (or (rect/bounding-rect (keep #(get-in % [:data :rect]) objects))
                   {:x 0 :y 0 :width 0 :height 0})
        {:keys [x y width height]} (-> bounds
                                       (update :x - pad) (update :y - pad)
                                       (update :width + (* 2 pad)) (update :height + (* 2 pad)))]
    (server/render-to-static-markup
     (into [:svg {:xmlns "http://www.w3.org/2000/svg" :width "100%" :height "100%"
                  :viewBox (str/join " " [x y width height])}]
           (keep object-svg) objects))))

(defn- fresh-iframe!
  "A hidden iframe at the end of the body, replacing the last. Original: IRf."
  []
  (some-> ^js @print-iframe .remove)
  (let [frame (js/document.createElement "iframe")]
    (.setAttribute frame "width" "0")
    (.setAttribute frame "height" "0")
    (.setAttribute frame "frameborder" "0")
    (js/document.body.appendChild frame)
    (.setAttribute (.. frame -contentDocument -body) "style" "height: 100%; margin: 0 0;")
    (reset! print-iframe frame)
    frame))

(defn print-board!
  "Prints board `file-id`. Original: KRf with JRf."
  [file-id]
  (let [^js frame (fresh-iframe!)
        doc (.-contentDocument frame)
        markup (board-svg @flow/app-db file-id)]
    (set! (.-innerHTML (.-head doc))
          (str "<link rel='stylesheet' href='" fonts-css "'><style>text{white-space:pre}</style>"))
    (set! (.-innerHTML (.-body doc)) markup)
    (-> (.-ready js/document.fonts)
        (.then (fn [] (some-> (.-contentWindow frame) .print))))
    true))

(defn- snackbar! [m] (flow/dispatch :app.snackbar.state/show-snackbar m))

(defn- selected-ids [db vk] (seq (flow/sub db :board.selection.state/selected-object-ids vk)))

(defn copy-as-svg!
  "Copies the selected objects (or all) as SVG text. Original: DGg."
  [db vk]
  (let [markup (board-svg db (:file-id vk) :ids (selected-ids db vk) :pad 8)
        id (random-uuid)]
    (snackbar! {:id id :title "Copying as SVG..." :icon :check-square-outline-20 :duration nil})
    (-> (.writeText js/navigator.clipboard markup)
        (.then #(snackbar! {:id id :title "Copied as SVG" :icon :check-square-outline-20
                            :icon-color "oklch(73% 0.108778 184)"}))
        (.catch #(snackbar! {:id id :title "Couldn't copy as SVG, please try again" :icon :alert-triangle-20
                             :icon-color "oklch(70% 0.1776 16)"})))
    nil))

(defn copy-as-png!
  "Copies the selected objects (or all) as a PNG image drawn from their SVG,
  on `background` (a css color) or transparent. Original: BGg."
  [db vk & {:keys [background]}]
  (let [markup (board-svg db (:file-id vk) :ids (selected-ids db vk) :pad 8)
        [_ _ w h] (map js/parseFloat (str/split (second (re-find #"viewBox=\"([^\"]*)\"" markup)) #" "))
        img (js/Image.)
        id (random-uuid)]
    (snackbar! {:id id :title "Copying as image..." :icon :check-square-outline-20 :duration nil})
    (set! (.-onload img)
          (fn []
            (let [scale 2
                  canvas (js/document.createElement "canvas")
                  ^js ctx (.getContext canvas "2d")]
              (set! (.-width canvas) (* scale (js/Math.ceil w)))
              (set! (.-height canvas) (* scale (js/Math.ceil h)))
              (when background (set! (.-fillStyle ctx) background) (.fillRect ctx 0 0 (.-width canvas) (.-height canvas)))
              (.drawImage ctx img 0 0 (.-width canvas) (.-height canvas))
              (.toBlob canvas
                       (fn [blob]
                         (-> (.write js/navigator.clipboard #js [(js/ClipboardItem. #js {"image/png" blob})])
                             (.then #(snackbar! {:id id :title "Copied as image" :icon :check-square-outline-20
                                                 :icon-color "oklch(73% 0.108778 184)"}))
                             (.catch #(snackbar! {:id id :title "Couldn't copy as image, please try again"
                                                  :icon :alert-triangle-20 :icon-color "oklch(70% 0.1776 16)"}))))
                       "image/png"))))
    (set! (.-src img)
          (str "data:image/svg+xml;charset=utf-8,"
               (js/encodeURIComponent (str/replace markup "<svg " (str "<svg width=\"" w "\" height=\"" h "\" ")))))
    nil))
