(ns board.text.layout
  "Laying out the text blocks of an object: measuring runs in the board font
  and breaking them into lines. The original lays text out with its own text
  engine (editor.*, hicmap); this measures with the browser's canvas text
  metrics, which give the same widths for the board fonts, rounded to 1/16px
  as the original's font metrics are."
  (:require [editor.core.model.nodes :as nodes]))

(def font-family "Dinsical, system-ui, sans-serif")

(defonce ^:private ctx (delay (.getContext (js/document.createElement "canvas") "2d")))

(defonce ^{:private true
           :doc "The bold and italic faces load up front: text is measured with
  them before anything on the page has used them."}
  load-faces
  (when (exists? js/document.fonts)
    (doseq [style ["bold " "italic " "italic bold " ""]]
      (.catch (.load js/document.fonts (str style "16px Dinsical")) (fn [_] nil)))
    (.catch (.load js/document.fonts "16px Monsical") (fn [_] nil))))

(def code-font-family "Monsical, Courier, monospace")

(def ^:dynamic *style*
  "How the block being laid out is set: {:bold? :mono? :lh} (headings are
  bold, code blocks monospace at 85%, and a heading's line height is its
  own)."
  nil)

(def heading-factors
  "A heading's font size and line height, as a multiple of the text's.
  Measured from the original's board text (30.6px for 18px text …)."
  {:h1 1.7 :h2 1.35 :h3 1.1})

(def title-sizes
  "A label's font size and line height, by the font size of the component it
  labels. Original: cii and dii."
  {13 [11 12] 15 [13 16] 18 [15 20] 21 [15 20] 27 [18 24] 36 [21 28]})

(def code-block-padding
  "The room a code block takes around its text: left and right, top and
  bottom."
  {:x 8 :y 8})

(defn font-css
  "The CSS font of text at `font-size` with `marks` (:b bold, :i italic,
  :code the code font at 85%)."
  [font-size marks]
  (if (contains? marks :code)
    (str (* 0.85 font-size) "px " code-font-family)
    (str (if (contains? marks :i) "italic " "") (if (contains? marks :b) "bold " "") font-size "px " font-family)))

(defn measure
  "Width of `text` at `font-size` (with `marks`): each word and each run of
  spaces measured on its own in 1/64px steps, the layout unit of the
  original's measurements, and added up."
  [text font-size & [marks]]
  (if (empty? text)
    0
    (let [^js c @ctx]
      (set! (.-font c) (cond (:mono? *style*) (str font-size "px " code-font-family)
                             (:bold? *style*) (font-css font-size (conj (set marks) :b))
                             :else (font-css font-size marks)))
      (reduce + 0 (map #(/ (js/Math.round (* 64 (.-width (.measureText c %)))) 64)
                       (re-seq #"\S+|\s+" text))))))

(def ^:private board-text-sizes
  "The board text sizes by font size: line height, list indent spacing,
  checkbox size, border width and radius, strike-through thickness.
  Original: oxb (font size, line height, decoration thickness) and the
  :board-text/<size> editor themes (zD)."
  (into {}
        (map (fn [[fs lh spacing checkmark check-border check-radius thickness bullet]]
               [fs {:lh lh :spacing spacing :checkmark checkmark :check-border check-border
                    :check-radius check-radius :thickness thickness :bullet bullet}]))
        [[13 16 25 10 2 3 1 3] [15 20 28 14 2 3 1 4] [18 24 32 16 2 3 1 5] [21 28 36 18 2 3 1 6]
         [27 36 44 22 2.5 4 2 7] [36 48 56 28 3 5 2 8] [60 72 86 48 5 6 3 10] [90 108 126 69 8 8 5 14]
         [126 144 172 90 12 12 7 30] [220 252 298 160 18 18 12 44] [385 444 512 276 36 24 21 64]
         [675 792 896 500 50 42 37 120]]))

(defn size-metrics
  "The metrics of text at `font-size` (scaled from 27px for other sizes)."
  [font-size]
  (or (board-text-sizes font-size)
      (let [k (/ font-size 27)]
        {:lh (js/Math.round (* font-size (/ 4 3))) :spacing (js/Math.round (* 44 k)) :checkmark (* 22 k)
         :check-border 2.5 :check-radius 4 :thickness 2 :bullet 7})))

(defn block-style
  "How block `tag` of text at `font-size` is set: {:font-size :lh :bold?
  :mono? :factor}."
  [tag font-size]
  (let [lh (:lh (size-metrics font-size))]
    (cond
      (heading-factors tag) (let [f (heading-factors tag)]
                              {:font-size (* f font-size) :lh (* f lh) :bold? true :factor f})
      (= :code-block tag) {:font-size (* 0.85 font-size) :lh lh :mono? true}
      (= :title tag) (let [[fs lh] (get title-sizes font-size [15 20])]
                       {:font-size fs :lh lh :bold? true :title? true})
      :else {:font-size font-size :lh lh})))

(defn line-height
  "Line height for `font-size` (18 -> 24, 27 -> 36, 60 -> 72)."
  [font-size]
  (:lh (size-metrics font-size)))

(defn baseline
  "Offset of the baseline from the top of a line. Original: rQc."
  [font-size]
  (let [lh (line-height font-size)
        pad (js/Math.ceil (/ (- lh font-size) 2))
        descent (/ font-size 6)]
    ;; (The smallest size sits a bit lower than the rest do: 12.5, measured.)
    (if (= 13 font-size) 12.5 (- lh pad descent))))

(defn style-baseline
  "Offset of the baseline from the top of a line of a block set in `style`
  (see block-style) at `font-size`. Measured from the original's headings
  and code blocks; plain text uses `baseline`."
  [style font-size]
  (let [lh (:lh style)]
    (cond (and (:bold? style) (not (:title? style))) (- (:font-size style) (if (> (:font-size style) 30) 0.2 0.1))
          (:mono? style) (/ (js/Math.ceil (* 2 (- lh (* (/ 7 24) lh)))) 2)
          :else (baseline font-size))))

(defn block-text
  "The plain text of a content block: the strings in its :content, marked
  runs ([:b \"text\"]) included, a soft return as \"\\n\"."
  [block]
  (nodes/text (:content block)))

(defn- mark-set [marks] (set (map nodes/mark-key marks)))

(def ^:private ref-sizes
  "A mention's gap, icon and padding by font size: [padding gap icon]. Original: the
  :board-text/<size> editor themes' PI, MI and NI (Z9 times each size's factor)."
  {13 [2.5 2 10] 15 [3.75 3 14] 18 [5 4 16] 21 [6.25 5 18] 27 [7.5 6 24] 36 [8.75 7 32] 60 [12.5 10 48]
   90 [20 16 64] 126 [35 28 96] 220 [50 40 192] 385 [80 64 320] 675 [120 96 512]})

(defn ref-metrics
  "The room a mention's chip takes at `font-size`: {:pad (before and after the
  text), :gap (between the icon and the text), :icon (its size)}. The chip
  starts with the padding, the icon and the gap, and ends with the padding.
  Original: Izh and Gzh."
  [font-size]
  (let [[pad gap icon] (or (ref-sizes font-size)
                           (let [k (/ font-size 27)] [(* 7.5 k) (* 6 k) (* 24 k)]))]
    {:pad pad :gap gap :icon icon :left (+ pad gap icon) :right pad}))

(defn- ref-mark [marks] (some #(when (= :ref (nodes/mark-key %)) %) marks))

(defn- mark-refs
  "`leaves` with :ref-first? and :ref-last? on the ones that start or end a
  mention (a mention is the leaves in a row under the same :ref mark)."
  [leaves]
  (let [v (vec leaves)]
    (vec (map-indexed
          (fn [i l]
            (if-let [m (ref-mark (:marks l))]
              (assoc l
                     :ref-first? (not= m (some-> (nth v (dec i) nil) :marks ref-mark))
                     :ref-last? (not= m (some-> (nth v (inc i) nil) :marks ref-mark)))
              l))
          v))))

(def code-padding
  "The room inline code takes beside its text: border and padding on each
  side, and its right margin. Original: the :code mark style (yD: 1px
  border, 2px 5px padding, 1px margin)."
  {:left 6 :right 7})

(defn- measure-leaf
  "Width of `text` in a run marked `marks`. A soft return takes no room."
  [text font-size marks]
  (let [ms (mark-set marks)]
    (cond (= "\n" text) 0
          (:mono? *style*) (measure text font-size ms)
          (contains? ms :code) (+ (measure text font-size ms) (:left code-padding) (:right code-padding))
          :else (measure text font-size ms))))

(declare piece-width)

(def ^:private ref-margin
  "The room after a mention's chip, outside it. Original: Gzh's margin."
  2)

(defn- piece-advance
  "How far a piece (or run) moves the line along: its width and the margin after a mention."
  [{:keys [rmargin] :as piece} font-size]
  (+ (piece-width piece font-size) (or rmargin 0)))

(defn- piece-width
  "The width of a piece (or run): its text and, as the part of a mention that
  starts or ends it, the room of the chip's icon or its end."
  [{:keys [text marks lpad rpad]} font-size]
  (+ (measure-leaf text font-size marks) (or lpad 0) (or rpad 0)))

(def ^:private ^:dynamic *font-size* 27)

(defn- trim-end [s] (.replace s #"\s+$" ""))

(defn- range-pieces
  "The parts of `leaves` (with their :start offsets) from `from` to `to`."
  [leaves from to]
  (keep (fn [{:keys [start text ref-first? ref-last?] :as l}]
          (let [end (+ start (count text))
                a (max from start) b (min to end)]
            (when (< a b)
              (cond-> (assoc l :text (subs text (- a start) (- b start)))
                (and ref-first? (= a start)) (assoc :lpad (:left (ref-metrics *font-size*)))
                (and ref-last? (= b end)) (assoc :rpad (:right (ref-metrics *font-size*)) :rmargin ref-margin)))))
        leaves))

(defn- pieces-width [pieces font-size]
  (reduce + 0 (map #(piece-advance % font-size) pieces)))

(defn- fit-width
  "Width of the text from `from` to `to`, trailing white space left out."
  [leaves text from to font-size]
  (let [trimmed (count (trim-end (subs text from to)))]
    (pieces-width (range-pieces leaves from (+ from trimmed)) font-size)))

(defn- line-width
  "The width a line takes up: its runs, without the white space that ends
  it in plain text (a marked run keeps its trailing spaces)."
  [runs font-size]
  (let [runs (loop [runs (vec runs)]
               (let [r (peek runs)]
                 (if (and r (every? #(= :ref (nodes/mark-key %)) (:marks r)) (re-find #"\s$" (:text r)))
                   (let [t (trim-end (:text r))]
                     (if (empty? t) (recur (pop runs)) (conj (pop runs) (assoc r :text t))))
                   runs)))]
    (pieces-width runs font-size)))

(defn- break-ranges
  "Where the lines of `text` start and end: [[from to] …]. Lines break
  after the last word that fits, inside a word longer than a line, and after
  a soft return."
  [leaves text font-size max-width]
  ;; A word also ends after a slash (URLs break at their parts).
  (let [tokens (re-seq #"\n|[^\s/]*/+[^\S\n]*|[^\s/]+[^\S\n]*|[^\S\n]+" text)
        fits? (fn [from to] (or (nil? max-width) (<= (fit-width leaves text from to font-size) max-width)))]
    (loop [lines [] from 0 pos 0 tokens tokens]
      (if-let [tok (first tokens)]
        (let [end (+ pos (count tok))]
          (cond
            (= "\n" tok) (recur (conj lines [from end]) end end (rest tokens))
            (fits? from end) (recur lines from end (rest tokens))
            ;; The word starts a line of its own.
            (and (< from pos) (fits? pos end)) (recur (conj lines [from pos]) pos end (rest tokens))
            ;; Too long for any line: it breaks after the last letter that fits.
            :else (let [[lines from] (loop [lines (cond-> lines (< from pos) (conj [from pos]))
                                            from (if (< from pos) pos from)
                                            i pos]
                                       (cond (>= i end) [lines from]
                                             (or (= i from) (fits? from (inc i))) (recur lines from (inc i))
                                             :else (recur (conj lines [from i]) i i)))]
                    (recur lines from end (rest tokens)))))
        (conj lines [from pos])))))

(defn- run-line-height
  "A line's height: the line height of its font, half a pixel more with
  inline code on it (its box)."
  [runs font-size]
  (let [lh (or (:lh *style*) (line-height font-size))]
    (if (and (not (:mono? *style*)) (some #(contains? (mark-set (:marks %)) :code) runs))
      (+ lh 0.5)
      lh)))

(defn lines-height
  "The height `lines` take up."
  [lines]
  (reduce + 0 (map :height lines)))

(declare lay-out-block*)

(defn lay-out-block
  "The lines of `content` (a block's :content) at `font-size`, no wider
  than `max-width` (nil: no limit): [{:text :width :runs}], each run
  {:text :marks :ids :x :width} with :x from the line's start. Lines keep
  their trailing spaces, as the original's do."
  [content font-size max-width]
  (binding [*font-size* font-size]
    (lay-out-block* content font-size max-width)))

(defn- lay-out-block*
  [content font-size max-width]
  (let [leaves (mark-refs (second (reduce (fn [[start out] l] [(+ start (count (:text l))) (conj out (assoc l :start start))])
                                          [0 []] (nodes/leaves-with-ids content))))
        text (apply str (map :text leaves))]
    (if (empty? text)
      [{:text "" :width 0 :height (or (:lh *style*) (line-height font-size)) :runs [{:text "" :marks [] :ids [] :x 0 :width 0}]}]
      (mapv (fn [[from to]]
              (let [pieces (range-pieces leaves from to)
                    runs (second (reduce (fn [[x out] p]
                                           (let [w (piece-width p font-size)]
                                             [(+ x w (or (:rmargin p) 0)) (conj out (-> (select-keys p [:text :marks :ids :lpad :rpad :rmargin]) (assoc :x x :width w)))]))
                                         [0 []] pieces))]
                {:text (subs text from to) :runs runs :width (line-width runs font-size)
                 :height (run-line-height runs font-size)}))
            (break-ranges leaves text font-size max-width)))))

(defn break-lines
  "Greedy word wrap of plain `text` into lines no wider than `max-width`."
  [text font-size max-width]
  (lay-out-block (if (empty? text) [] [text]) font-size max-width))

(defn text-width
  "The width the lines take up (whole pixels)."
  [lines]
  (js/Math.ceil (reduce max 0 (map :width lines))))
