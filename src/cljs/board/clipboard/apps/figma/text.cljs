(ns board.clipboard.apps.figma.text
  "The text of a FigJam node: its characters and the style each has (a bold, italic, struck,
  underlined or linked stretch), cut into the blocks the lines of its text say (a heading, a bulleted or
  numbered item, else a paragraph, as deep as its indentation), and the size most of it has and how it
  is aligned. The text of a shape or a sticky note is on a node that lies in it.
  Original: QCf with aCf, cCf, fCf and hCf (main.js:258928-258953, 259030-259119)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.figma.kiwi :as kiwi]
            [clojure.string :as str]))

(def ^:private line-separator
  "The character of a soft return (U+2028)."
  (js/String.fromCharCode 8232))

(def ^:private pieces
  "The stretches of a text without a line break, and the breaks."
  (re-pattern (str "[^\\n" line-separator "]+|[\\n" line-separator "]")))

(defn part
  "The node of generated data `n` holds for the part of it numbered `k` (0 its body, 1 its text).
  Original: aCf."
  [n k]
  (some (fn [o]
          (let [g (get-in o [:guidPath :guids])]
            (when (and (= 1 (count g)) (= [4e7 k] [(:sessionID (first g)) (:localID (first g))])) o)))
        (get-in n [:nodeGenerationData :overrides])))

(defn body
  "The node whose fills and strokes are those of node `n`: the one it was given (:figma/body, by
  board.clipboard.apps.figma.prepare), else itself with those of its body. Original: cCf."
  [n]
  (or (:figma/body n) (merge n (part n 0))))

(defn text-node
  "The node whose characters are those of `n`: the one it was given (:figma/text), itself, else its text
  part. Original: fCf."
  [n]
  (or (:figma/text n) (when (:textData n) n) (part n 1)))

(defn- vertical-align [{:keys [type]} d]
  (if (= "SHAPE_WITH_TEXT" type)
    :center
    (case (:textAlignVertical d) "CENTER" :center "BOTTOM" :bottom :top)))

(defn- leaf-of
  "The leaf of text `s` in the style `st` (the text node with the override of the stretch). Original:
  the marks of QCf."
  [s st]
  (let [font (str/lower-case (or (get-in st [:fontName :style]) ""))
        url (get-in st [:hyperlink :url])]
    {:text s
     :marks (cond-> []
              (and (string? url) (build/http-url? url)) (conj [:a {:href url}])
              (= "UNDERLINE" (:textDecoration st)) (conj :u)
              (= "STRIKETHROUGH" (:textDecoration st)) (conj :s)
              (str/includes? font "italic") (conj :i)
              (re-find #"bold|semibold|heavy|black" font) (conj :b))}))

(defn read-text
  "{:blocks [{:tag :indent :leaves}] :font-size :align :vertical-align} of the text of node `n`, nil when
  it has none. `soft-returns?`: whether the object's text has soft returns (else they break
  lines). Original: QCf."
  [n soft-returns?]
  (when-let [d (text-node n)]
    (let [{:keys [characters characterStyleIDs styleOverrideTable lines]} (:textData d)
          s (if (string? characters) characters "")
          _ (when (> (count s) 100000) (kiwi/reject! :too-large))
          chars (vec (js/Array.from s))
          styles (into {} (map (juxt :styleID identity)) styleOverrideTable)
          ids (vec characterStyleIDs)
          style-ids (mapv (fn [i] (let [id (get ids i 0)] (if (contains? styles id) id 0))) (range (count chars)))
          style-of (fn [id] (merge d (get styles id)))
          runs (partition-by second (map vector chars style-ids))
          {:keys [blocks current line]}
          (reduce
           (fn [acc run]
             (let [st (style-of (second (first run)))
                   text (apply str (map first run))]
               (reduce (fn [{:keys [line] :as acc} piece]
                         (cond
                           (or (= "\n" piece) (and (not soft-returns?) (= line-separator piece)))
                           (cond-> (-> acc
                                       (update :blocks conj {:line line :content (:current acc)})
                                       (assoc :current []))
                             (= "\n" piece) (update :line inc))
                           (= line-separator piece) (update acc :current conj {:text "" :marks [:soft-return]})
                           :else (update acc :current conj (leaf-of piece st))))
                       acc (re-seq pieces text))))
           {:blocks [] :current [] :line 0} runs)
          blocks (conj blocks {:line line :content current})
          sizes (reduce-kv (fn [m id n] (update m (or (:fontSize (style-of id)) 16) (fnil + 0) n)) {} (frequencies style-ids))
          size (ffirst (sort-by (fn [[size n]] [(- n) size]) sizes))]
      {:blocks (mapv (fn [{:keys [line content]}]
                       (let [{:keys [lineType indentationLevel]} (get lines line)]
                         {:tag (case lineType "HEADER" :h1 "UNORDERED_LIST" :ul "ORDERED_LIST" :ol :p)
                          :indent (max 0 (min 8 (dec (or indentationLevel 0))))
                          :leaves (if (seq content) content [{:text "" :marks []}])}))
                     blocks)
       :font-size (or size (:fontSize d))
       :align (case (:textAlignHorizontal d) "CENTER" :center "RIGHT" :right :left)
       :vertical-align (vertical-align n d)})))
