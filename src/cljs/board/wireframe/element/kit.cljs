(ns board.wireframe.element.kit
  "What the wireframe components share: theme colors, a component's text laid
  out in its box, and the text rects stored in its blocks. Original: the
  common parts of the wireframe renderers (main.js:468251-468500)."
  (:require [board.object.render :as render]
            [red.color]
            [board.text.layout :as layout]
            [theme.model.token :as token]))

(def font-size 18)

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
