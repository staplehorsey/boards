(ns board.print.state
  "Printing the board: its objects are drawn as an SVG into the document of
  a hidden iframe, which is printed. Original: KRf with IRf (the iframe) and
  JRf (fonts, the markup, window.print), the SVG from the static board
  renderer $Qf (main.js:280044-280335).
  TODO(port): image attachments' presigned urls, and the board's view
  options (comment badges and the like) the original's renderer takes."
  (:require [board.group.state :as group]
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
  "The markup of the SVG of the objects of board `board-id` as drawn now, in
  their order, with room around them. Original: $Qf."
  [db board-id]
  (let [items (get-in db [:items board-id :woc :items])
        objects (->> (vals (get-in db [::transient/objects board-id]))
                     (remove :deleted)
                     (filter #(or (get-in % [:data :gfx]) (get-in % [:data :rgfx])))
                     (sort-by #(group/absolute-order items %) vindex/compare-keys))
        bounds (or (rect/bounding-rect (keep #(get-in % [:data :rect]) objects))
                   {:x 0 :y 0 :width 0 :height 0})
        {:keys [x y width height]} (-> bounds
                                       (update :x - padding) (update :y - padding)
                                       (update :width + (* 2 padding)) (update :height + (* 2 padding)))]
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
