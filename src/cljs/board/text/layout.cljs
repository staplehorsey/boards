(ns board.text.layout
  "Laying out the text blocks of an object: measuring runs in the board font
  and breaking them into lines. The original lays text out with its own text
  engine (editor.*, hicmap); this measures with the browser's canvas text
  metrics, which give the same widths for the board fonts, rounded to 1/16px
  as the original's font metrics are."
  (:require [clojure.set]))

(def font-family "Dinsical, system-ui, sans-serif")

(defonce ^:private ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defn font-css
  "The CSS font of text at `font-size` with `marks` (:b bold, :i italic)."
  [font-size marks]
  (str (if (contains? marks :i) "italic " "") (if (contains? marks :b) "bold " "") font-size "px " font-family))

(defn measure
  "Width of `text` at `font-size` (with `marks`), rounded up to a 1/16px
  step (rounding to the nearest step makes \"Child\" at 21px one pixel
  narrower than the original's)."
  [text font-size & [marks]]
  (if (empty? text)
    0
    (let [^js c @ctx]
      (set! (.-font c) (font-css font-size marks))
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

(defn- node-text [node]
  (if (string? node) node (apply str (map node-text (rest node)))))

(defn block-text
  "The plain text of a content block: the strings in its :content, marked
  runs ([:b \"text\"]) included."
  [block]
  (apply str (map node-text (:content block))))

(defn- leaf-marks
  "The marks on each text run of `node`."
  [node marks]
  (if (string? node)
    (when (seq node) [marks])
    (mapcat #(leaf-marks % (conj marks (first node))) (rest node))))

(defn block-marks
  "The marks every run of `block` has (the block's own font).
  TODO(port): runs with different marks in one block."
  [block]
  (let [ms (mapcat #(leaf-marks % #{}) (:content block))]
    (if (seq ms) (reduce clojure.set/intersection ms) #{})))

(defn- trim-end [s] (.replace s #"\s+$" ""))

(defn break-lines
  "Greedy word wrap of `text` into lines no wider than `max-width` (nil: no
  limit). Lines keep their trailing spaces, as the original's do.
  TODO(port): breaking words longer than a line, hard line breaks, marks."
  [text font-size max-width & [marks]]
  (let [tokens (or (re-seq #"\S+\s*|\s+" text) [""])]
    (->> (reduce (fn [lines token]
                   (let [current (peek lines)
                         candidate (str current token)]
                     (if (and max-width (seq current)
                              (> (measure (trim-end candidate) font-size marks) max-width))
                       (conj lines token)
                       (conj (pop lines) candidate))))
                 [""]
                 tokens)
         ;; A marked run is measured with its trailing spaces (the original
         ;; trims only plain text).
         (mapv (fn [line] {:text line :width (measure (if (seq marks) line (trim-end line)) font-size marks) :marks marks})))))

(defn text-width
  "The width the lines take up (whole pixels)."
  [lines]
  (js/Math.ceil (reduce max 0 (map :width lines))))
