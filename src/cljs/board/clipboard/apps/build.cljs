(ns board.clipboard.apps.build
  "What the converters of other apps' clipboards (Excalidraw, Miro, Lucidchart, Figma) have in
  common, apart from connectors (board.clipboard.apps.connector) and tables (board.clipboard.apps.table):
  the sizes of text they pick from, text made of lines or of blocks, an object placed in a rect, drawn
  in a look, turned to a quarter turn, a group, and the objects put in the group or frame they lie in.
  A converter makes the objects of the board it pastes into ({:objects [...] :copy-id id}, see
  board.clipboard.apps)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.clipboard.data :as data]
            [board.editor.state :as editor]
            [board.freehand.model :as freehand]
            [board.object.render :as render]
            [board.text.state :as text-state]
            [clojure.string :as str]
            [editor.code-block.languages :as languages]
            [editor.core.model.html :as html]
            [geom.paper :as paper]
            [geom.rect :as rect]
            [uni.core.str-index :as str-index]))

(defn font-size-key
  "The text size of `object` nearest to `px`, the larger on a tie. Original: ozf."
  [object px]
  (when (and (rect/finite-number? px) (pos? px))
    (->> (map-indexed vector (text-state/supported-text-sizes object))
         (sort-by (fn [[i k]] [(js/Math.abs (- px (render/text-font-sizes k))) (- i)]))
         first second)))

(defn lines-content
  "The content of `text`: a block a line. Original: VAf."
  [text]
  (second (reduce (fn [[prev out] line]
                    (let [k (str-index/key-between prev nil)]
                      [k (assoc out (random-uuid) {:tag :p :idx k :content (if (seq line) [line] [])})]))
                  [nil {}] (str/split text #"\r?\n" -1))))

(def ^:private list-tags #{:ul :ol :checklist})

(defn- indent-lists-after-text
  "The list blocks that follow text, one level further in (as the original's HTML reader
  leaves them for a paste that doesn't start with the list)."
  [blocks]
  (second (reduce (fn [[shift out] block]
                    (let [list? (list-tags (:tag block))
                          prev-text? (and (seq out) (not (list-tags (:tag (peek out)))))
                          shift (cond (not list?) 0 prev-text? 1 :else shift)]
                      [shift (conj out (if (and list? (pos? shift)) (update block :indent (fnil + 0) shift) block))]))
                  [0 []] blocks)))

(defn html-content
  "The content of the HTML `text` for an object of `object-type`, as its editor reads it
  (the tags it supports): nil when it holds no text. When it can't be read, its text
  stripped of tags. Original: MUf with WYb."
  [object-type text]
  (when (and (string? text) (not (str/blank? text)))
    (try
      (some-> (html/parse-blocks text {:block-tags (editor/supported-block-tags object-type)
                                       :inline-tags (editor/supported-inline-tags object-type)})
              indent-lists-after-text
              data/blocks->content)
      (catch :default _
        (data/blocks->content [{:tag :p :leaves [{:text (str/trim (str/replace text #"<[^>]*>" " ")) :marks []}]}])))))

(defn points-rect
  "The rect that encloses the board points `pts`. Original: Vq of rects of no size."
  [pts]
  (rect/bounding-rect (map #(assoc % :width 0 :height 0) pts)))

(defn group-object
  "A group of `rect` (the whole it holds) in board `file-id`."
  [file-id rect]
  {:item-id (random-uuid) :parent-id file-id :item-type :object
   :data {:object-type :group :v 91 :content nil :rect rect}})

(defn placed
  "`object` in `rect` (the position down to whole units, the size up) turned by `angle`, its ideal size
  the size of the rect, not autosized. A shape or a sticky note keeps the size it ideally has as its
  size, as the original's rendering of it (YTe) leaves it. Original: K0 (Lucid), tx with Lwb and Uwb
  (FigJam)."
  [object rect angle]
  (let [whole (rect/round-out rect)
        size (select-keys rect [:width :height])]
    (-> object
        (update :data dissoc :autosize)
        (assoc-in [:data :rect] (if (contains? #{:shape :simple-note} (get-in object [:data :object-type]))
                                  (merge whole size)
                                  whole))
        (update-in [:data :ideal-size] merge size)
        (assoc-in [:data :angle] angle))))

(defn with-look
  "`object` drawn as `look` says ({:color :deco :no-fill?} of board.clipboard.apps.palette/look): no color
  leaves its own, no fill goes with an outline where the deco was fill. Original: Hx, hx and Hwb."
  [object {:keys [color deco no-fill?]}]
  (cond-> (assoc-in object [:data :style :deco] deco)
    color (assoc-in [:data :style :color] color)
    no-fill? (assoc-in [:data :style :no-fill?] true)
    (not no-fill?) (update-in [:data :style] dissoc :no-fill?)
    (and no-fill? (= :fill deco)) (assoc-in [:data :style :deco] :outline)))

(defn http-url?
  "Whether `s` is an http or https link. Original: VZa."
  [s]
  (boolean (and (string? s) (re-find #"^https?://\S+$" s))))

(defn blocks-content
  "The content of `blocks` for an object of `type`: the blocks the type has, with the marks it has, each
  with its indent (0 where it has none)."
  [blocks type]
  (let [content (data/blocks->content (html/restrict blocks {:block-tags (editor/supported-block-tags type)
                                                               :inline-tags (cond-> (editor/supported-inline-tags type)
                                                                              (editor/soft-returns? type) (conj :soft-return))}))]
    (update-vals content #(update % :indent (fnil identity 0)))))

(defn quarter-turned
  "{:rect :angle} of `rect` turned `angle` degrees, as a quarter turn: the angle the nearest quarter, the
  sides swapped (about its center) for a sideways one, the numbers rounded to 6 decimals. Original:
  GPf, pEf with dZa."
  [{:keys [rect angle]}]
  (let [a (mod (* 90 (js/Math.round (/ (or angle 0) 90))) 360)
        {:keys [x y width height]} (if (contains? #{90 270} a)
                                     {:x (+ (:x rect) (/ (- (:width rect) (:height rect)) 2)) :y (+ (:y rect) (/ (- (:height rect) (:width rect)) 2))
                                      :width (:height rect) :height (:width rect)}
                                     rect)
        r6 #(/ (js/Math.round (* % 1e6)) 1e6)]
    {:angle a :rect {:x (r6 x) :y (r6 y) :width (r6 width) :height (r6 height)}}))

(defn nest
  "The objects of `order` (ids) of `objects` (id -> object), each with the group or frame it lies in
  as its parent object, a group as big as what it holds, and a group that holds nothing left out.
  `parent`: id -> the id of what it lies in (that has an object or not; the nearest that has one is
  its parent object). Original: Hzf, Izf and the parent objects of the converters."
  [objects order parent]
  (let [owner (fn [id] (loop [p (parent id) steps 0]
                         (cond (or (nil? p) (> steps 64)) nil
                               (contains? objects p) p
                               :else (recur (parent p) (inc steps)))))
        group? (fn [id] (= :group (get-in objects [id :data :object-type])))
        held (loop [todo (keep owner (remove group? (keys objects))) seen #{}]
               (if-let [id (first todo)]
                 (if (contains? seen id)
                   (recur (rest todo) seen)
                   (recur (if-let [o (owner id)] (cons o (rest todo)) (rest todo)) (conj seen id)))
                 seen))
        live? (fn [id] (or (not (group? id)) (contains? held id)))
        members (group-by owner (filter live? (keys objects)))
        rect-of (fn rect-of [id]
                  (if (group? id)
                    (when-let [rs (seq (keep rect-of (get members id)))] (rect/bounding-rect rs))
                    (get-in objects [id :data :rect])))]
    (vec (keep (fn [id]
                 (when (and (contains? objects id) (live? id))
                   (let [o (get objects id)
                         p (owner id)
                         o (if (group? id) (some->> (rect-of id) (assoc-in o [:data :rect])) o)]
                     (when o
                       (cond-> o p (assoc-in [:data :parent-object-id] (:item-id (get objects p))))))))
               order))))

(defn code-syntax
  "The syntax a code block of language `name` (FigJam's PLAINTEXT, JAVASCRIPT, ...) has: that of the
  same name the editor has, plain for PLAINTEXT, else the one that is guessed. Original: rEf."
  [name]
  (let [k (when (string? name) (keyword (str/lower-case name)))]
    (cond (= "PLAINTEXT" name) :plain
          (contains? (set (map first languages/all)) k) k
          :else :auto)))

(defn link-object
  "A link object of board `file-id` to `url`, saying `title` (nothing without one). Original: R0d with :link."
  [file-id url title]
  {:item-id (random-uuid) :parent-id file-id :item-type :object
   :data {:object-type :link :link-type :web :url url :enrich-title nil :icon-url nil :v 91
          :content (lines-content (or title ""))
          :style {:vertical-align :center :text-align :left}
          :rect {:x 0 :y 0 :width 24 :height 24}}})

(defn cell-content
  "The content of `blocks` for a cell of a table: the blocks and marks a cell has, each block with its
  indent (0 where it has none). Original: LD with nEf."
  [blocks]
  (update-vals (data/blocks->content (html/restrict blocks {:block-tags #{:ul :code-block :block-quote :divider :ol :checklist :image :p}
                                                            :inline-tags #{:emoji :ref :highlight :block-placeholder :s :code :b :soft-return :i :a}}))
               #(update % :indent (fnil identity 0))))

(defn pen-style
  "The style of a freehand stroke `weight` wide: a marker for a highlighter, else a pen that is filled
  (thick) when it is wide. Original: xzf with HOg."
  [weight highlight?]
  (if highlight?
    {:type :marker}
    {:type :pen :deco (if (> weight 6) :fill :outline)}))

(defn pen-object
  "A freehand stroke of `style` along `path` (a paper path) in board `file-id`, in `rect` unless it has none (the
  rect that holds the stroke at its width). Original: xzf."
  [file-id path style rect]
  (let [rect (or rect (freehand/stroke-rect (freehand/bounds (paper/segments-of path)) (freehand/stroke-width style)))]
    {:item-id (random-uuid) :parent-id file-id :item-type :object
     :data {:object-type :freehand :style style :path path :v 91 :content nil :angle 0
            :rect rect :ideal-size (select-keys rect [:width :height])}}))

(defn stroke-path
  "A paper path through board `pts`, smoothed through them when `smooth?`."
  [pts smooth? closed?]
  (let [^js path (unipath/Unipath.fromPoints (clj->js pts) (boolean closed?))
        ^js path (if smooth? (.smooth path #js {:type "catmull-rom"}) path)]
    (paper/path (mapv (fn [^js seg]
                        [[(.. seg -point -x) (.. seg -point -y)]
                         [(.. seg -handleIn -x) (.. seg -handleIn -y)]
                         [(.. seg -handleOut -x) (.. seg -handleOut -y)]])
                      (array-seq (.getSegments path 0)))
                closed?)))

(defn stroke-extent
  "The rect that holds the stroke along `path` drawn in `style`: the bounds of the path, half the width of the
  line more on each side. Original: NAf."
  [path style]
  (let [{:keys [x y width height]} (freehand/bounds (paper/segments-of path))
        half (/ (freehand/stroke-width style) 2)]
    {:x (- x half) :y (- y half) :width (+ width (* 2 half)) :height (+ height (* 2 half))}))
