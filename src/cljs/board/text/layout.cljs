(ns board.text.layout
  "Laying out the text blocks of an object: measuring runs in the board font
  and breaking them into lines. The original lays text out with its own text
  engine (editor.*, hicmap); this measures with the browser's canvas text
  metrics, which give the same widths for the board fonts, rounded to 1/16px
  as the original's font metrics are.")

(def font-family "Dinsical, system-ui, sans-serif")

(defonce ^:private ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defn measure
  "Width of `text` at `font-size`, rounded up to a 1/16px step (rounding to
  the nearest step makes \"Child\" at 21px one pixel narrower than the
  original's)."
  [text font-size]
  (if (empty? text)
    0
    (let [^js c @ctx]
      (set! (.-font c) (str font-size "px " font-family))
      (/ (js/Math.ceil (* 16 (.-width (.measureText c text)))) 16))))

(defn line-height
  "Line height for `font-size` (18 -> 24, 27 -> 36)."
  [font-size]
  (js/Math.round (* font-size (/ 4 3))))

(defn baseline
  "Offset of the baseline from the top of a line. Original: rQc."
  [font-size]
  (let [lh (line-height font-size)
        pad (js/Math.ceil (/ (- lh font-size) 2))
        descent (/ font-size 6)]
    (- lh pad descent)))

(defn block-text
  "The plain text of a content block (strings in its :content)."
  [block]
  (apply str (filter string? (:content block))))

(defn- trim-end [s] (.replace s #"\s+$" ""))

(defn break-lines
  "Greedy word wrap of `text` into lines no wider than `max-width` (nil: no
  limit). Lines keep their trailing spaces, as the original's do.
  TODO(port): breaking words longer than a line, hard line breaks, marks."
  [text font-size max-width]
  (let [tokens (or (re-seq #"\S+\s*|\s+" text) [""])]
    (->> (reduce (fn [lines token]
                   (let [current (peek lines)
                         candidate (str current token)]
                     (if (and max-width (seq current)
                              (> (measure (trim-end candidate) font-size) max-width))
                       (conj lines token)
                       (conj (pop lines) candidate))))
                 [""]
                 tokens)
         (mapv (fn [line] {:text line :width (measure (trim-end line) font-size)})))))

(defn text-width
  "The width the lines take up (whole pixels)."
  [lines]
  (js/Math.ceil (reduce max 0 (map :width lines))))
