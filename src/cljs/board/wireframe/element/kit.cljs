(ns board.wireframe.element.kit
  "What the wireframe components share: theme colors, a component's text laid
  out in its box, and the text rects stored in its blocks. Original: the
  common parts of the wireframe renderers (main.js:468251-468500)."
  (:require [board.object.render :as render]
            [red.color]
            [board.text.layout :as layout]
            [board.text.state :as text]
            [theme.model.token :as token]))

(def font-size 18)

;; ---------------------------------------------------------------------------
;; Sizes. A component keeps its size at [:data :size] (xs, s, m, l0, xl or
;; xxl); the size menu and the shortcuts speak of xs to l2. Original: E$e,
;; F$e and the :w-element methods of WI, r_ and mxb (main.js:465976).

(def sizes
  "The sizes in order, as the size menu shows them."
  [:xs :s :m :l0 :l1 :l2])

(def ^:private stored->display {:xs :xs :s :s :m :m :l0 :l0 :l :l0 :xl :l1 :xxl :l2 :l1 :l0})
(def ^:private display->stored {:xs :xs :s :s :m :m :l0 :l0 :l1 :xl :l2 :xxl})

(defn size
  "The size of `object`, one of `sizes`. Original: WI of a wireframe element."
  [object]
  (stored->display (get-in object [:data :size]) :m))

(def ^:private text-metrics
  "Font size and line height of each size. Original: oxb (Jx, Kx)."
  {:xs [13 16] :s [15 20] :m [18 24] :l0 [21 28] :l1 [27 36] :l2 [36 48]})

(defn text-size
  "The size in pixels the text of `object` is set at."
  [object]
  (first (text-metrics (size object))))

(defn line-height [object] (second (text-metrics (size object))))

(defn by-size
  "What `table` (a map by size) holds for the size of `object`."
  [table object]
  (get table (size object)))

(def element-types
  "The object types that are wireframe elements (they have a size). Original:
  the types Xw makes :w-element."
  [:w-button :w-tag :w-input :w-dropdown :w-group :w-tabs :w-tooltip :w-toggle :w-slider :w-annotation :w-shape])

(doseq [t element-types]
  (defmethod text/font-size t [o] (size o))
  (defmethod text/supported-text-sizes t [_] sizes)
  (defmethod text/set-font-size t [o s] (assoc-in o [:data :size] (display->stored s))))

(defn color-of
  "[token-string css-color] of token `tok` for `color` in the light theme."
  [theme tok color]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(defn alpha-color-of
  "As `color-of`, with the color's alpha set to `alpha`; the token string
  names it too (wf-element-border/default/0.6)."
  [theme tok color alpha]
  [(str (token/token-str tok color) "/" alpha)
   (red.color/with-alpha (token/token->csscol tok color theme :light) alpha)])

(defn laid-out-text
  "The object's blocks at `size` no wider than `max-width`, with the lines of
  all of them and the width the widest takes."
  ([object max-width] (laid-out-text object font-size max-width))
  ([object size max-width]
   (let [laid-out (render/lay-out object size max-width)
         lines (mapcat :lines laid-out)]
     {:laid-out laid-out :lines lines :width (layout/text-width lines)
      :height (layout/lines-height lines)
      :empty? (not (render/has-text? object))})))

(defn with-block-rects
  "Stores in each of the object's blocks its :rect (`box`) and :text-rect
  (where its text is, from `text-box`'s top), in board coordinates, as the
  original does for a component's text."
  [object laid-out box text-box]
  (update-in object [:data :content]
             (fn [content]
               (first
                (reduce (fn [[content y] {:keys [id lines]}]
                          (let [h (layout/lines-height lines)]
                            [(update content id assoc :rect box :text-rect (assoc text-box :y y :height h))
                             (+ y h)]))
                        [content (:y text-box)] laid-out)))))

(defn ensure-ideal-width
  "A component keeps the width it first had as its :ideal-size, which text
  typed later doesn't change."
  [object width]
  (update-in object [:data :ideal-size] #(or % {:width width})))
