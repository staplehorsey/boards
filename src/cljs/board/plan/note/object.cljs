(ns board.plan.note.object
  "Note cards (object type :note), the cards of the notes mode: a tile with the
  title of its text. Original: board.plan.note (the :note methods of
  board.object.model, board.object.gfx and board.text.gfx, main.js:442097,
  472968, 271223-271330).
  A note's content is two blocks: a :title one (the title, the only text drawn
  on the board) and a :p one (its description, edited in the note's modal).
  A note is 216px wide and as tall as its size, :xs :s :m or :l0, makes it;
  while its title is edited it grows to take it. In a stack a note is as wide
  as the stack and sized by the stack's :stack-size."
  (:require [board.object.render :as render]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [items.model :as model]
            [theme.model.token :as token]
            [uni.core.str-index :as str-index]))

(def sizes
  "Per card size: the text's font size and line height (gqf), the room around
  the text (hqf), the room around the footer's badges (eqf), what the voting
  bubble keeps clear (JZm) and the smallest the card is (MUc)."
  {:xs {:font 13 :line 16 :min {:width 216 :height 44} :pad {:top 4 :right 8 :bottom 4 :left 8}
        :footer {:top 0 :right 5 :bottom 3 :left 5} :vote {:right 4 :bottom 4}}
   :s {:font 15 :line 20 :min {:width 216 :height 48} :pad {:top 4 :right 8 :bottom 4 :left 8}
       :footer {:top 0 :right 5 :bottom 3 :left 5} :vote {:right 4 :bottom 4}}
   :m {:font 18 :line 24 :min {:width 216 :height 108} :pad {:top 6 :right 12 :bottom 6 :left 12}
       :footer {:top 0 :right 11 :bottom 7 :left 5} :vote {:right 10 :bottom 7}}
   :l0 {:font 21 :line 28 :min {:width 216 :height 228} :pad {:top 14 :right 16 :bottom 18 :left 16}
        :footer {:top 0 :right 15 :bottom 12 :left 5} :vote {:right 10 :bottom 10}}})

(def default-size :m)

(def badge-size "A footer badge's square. Original: fqf." {:width 20 :height 20})

(defn in-stack? [object] (some? (get-in object [:data :parent-object-id])))

(defn normalize-size "Original: uBc." [size] (if (= :l1 size) :l0 size))

(defn card-size
  "A note's size; in a stack, the stack's. Original: ABc."
  [object]
  (let [s (when (in-stack? object) (normalize-size (get-in object [:data :stack-size])))]
    (normalize-size (or s (get-in object [:data :size]) default-size))))

(defn size-info [object] (sizes (card-size object)))

(defn vote-circle
  "The circle of the vote bubble on a note: 40 wide in its bottom right
  corner, clear of the room its size keeps for it. Original: cqf (with JZm)."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {:keys [right bottom]} (:vote (size-info object))]
    {:cx (- (+ x width) right 20) :cy (- (+ y height) bottom 20) :r 20}))

(defn color "Original: lJ (board.object.model/color)." [object] (get-in object [:data :style :color] :blue))

(defn min-size "Original: ux (min-object-size) :note." [object] (:min (size-info object)))

;; ---------------------------------------------------------------------------
;; The content: a title block and a description

(defn- ordered [object] (sort-by (comp str :idx val) (get-in object [:data :content])))

(defn title-entry
  "[id block] of the title block. Original: the :title tag (rBc, tBc)."
  [object]
  (some #(when (= :title (:tag (val %))) %) (ordered object)))

(defn title-text
  "The title, or nil. Original: sBc."
  [object]
  (let [entry (title-entry object)
        text (when entry (layout/block-text (val entry)))]
    (if (some? text) text (some-> (first (ordered object)) val layout/block-text))))

(defn title-of "The title as a string (empty without one)." [object] (or (title-text object) ""))

(defn description-text
  "The text of the blocks that are not the title, a line to a block."
  [object]
  (->> (ordered object)
       (remove #(= :title (:tag (val %))))
       (map (comp layout/block-text val))
       (str/join "\n")))

(defn description?
  "Whether the note says more than its title. Original: oBc."
  [object]
  (boolean (some #(and (not= :title (:tag (val %))) (not (str/blank? (layout/block-text (val %)))))
                 (ordered object))))

(defn empty-note?
  "Whether the note has no text at all. Original: nBc."
  [object]
  (every? (comp str/blank? layout/block-text val) (ordered object)))

(defn content
  "Content for a note titled `title` and described `description`; the blocks
  keep their ids and place when `like` (a note's content) has them."
  [title description & [like]]
  (let [sorted (sort-by (comp str :idx val) like)
        t (some #(when (= :title (:tag (val %))) %) sorted)
        p (some #(when (not= :title (:tag (val %))) %) sorted)
        t-idx (or (some-> t val :idx) "11")
        p-idx (or (some-> p val :idx) "12")]
    {(or (some-> t key) (random-uuid)) {:tag :title :idx t-idx :content (if (seq title) [title] [])}
     (or (some-> p key) (random-uuid)) {:tag :p :idx p-idx :content (if (seq description) [description] [])}}))

(defn with-title
  "`object` titled `title`, its description kept as it is. Original: tBc."
  [object title]
  (if-let [[id] (title-entry object)]
    (assoc-in object [:data :content id :content] (if (seq title) [title] []))
    (assoc-in object [:data :content] (content title (description-text object) (get-in object [:data :content])))))

(defn with-description [object description]
  (assoc-in object [:data :content] (content (title-of object) description (get-in object [:data :content]))))

(defn description-blocks
  "The blocks that are not the title, in order: [[id block] …]."
  [object]
  (vec (remove #(= :title (:tag (val %))) (ordered object))))

(defn with-description-blocks
  "`object` with `blocks` ([[id block] …], any tags: a rich description) as
  its description after its title."
  [object blocks]
  (let [[title-id title] (or (title-entry object) [(random-uuid) {:tag :title :idx "11" :content []}])
        reindexed (second (reduce (fn [[prev out] [id block]]
                                    (let [idx (str-index/key-between prev nil)]
                                      [idx (assoc out id (assoc block :idx idx))]))
                                  [(:idx title) {}] blocks))]
    (assoc-in object [:data :content] (assoc reindexed title-id title))))

(defn title-block
  "The title as the one paragraph the editor edits, and what is left of the
  content to put back after it."
  [object]
  (let [[id block] (title-entry object)]
    {(or id (random-uuid)) {:tag :p :idx (or (:idx block) (str-index/key-between nil nil))
                            :content (:content block [])}}))

;; ---------------------------------------------------------------------------
;; Footer badges

(defn badges
  "The footer's badges, in order: [:description], [:checklist-status s],
  [:watching], [:comments n] (the unread comments of the note's most unread
  thread; none without a thread), [:assignee id]. Original: footer-badges (trf)."
  [object {:keys [user-id comment-count]}]
  (let [followers (set (get-in object [:data :follower-ids]))
        assignee (get-in object [:data :assignee-id])
        checklist (let [items (filter #(= :checklist (:tag (val %))) (ordered object))]
                    (when (seq items) {:total (count items) :completed (count (filter #(:checked? (val %)) items))}))]
    (cond-> []
      (description? object) (conj [:description])
      checklist (conj [:checklist-status checklist])
      (and user-id (contains? followers user-id)) (conj [:watching])
      (some? comment-count) (conj [:comments comment-count])
      assignee (conj [:assignee assignee]))))

(defn footer-rects
  "Where the footer is and each badge: {:footer rect :badges [rect]}. Original: jqf."
  [object n]
  (let [{:keys [footer line pad]} (size-info object)
        {:keys [x y width height]} (get-in object [:data :rect])
        w (- (+ (:left footer) (:right footer) (* (+ (:width badge-size) 8) n)) 8)
        h (+ line (:bottom pad))
        area {:x (- (+ x width) w) :y (- (+ y height) h) :width w :height h}
        row-bottom (- (+ (:y area) (:height area)) (:bottom footer))
        row {:x (+ (:x area) (:left footer)) :y (- row-bottom (:height badge-size))
             :width (- w (:left footer) (:right footer)) :height (:height badge-size)}]
    {:footer area
     :badges (vec (for [i (range n)]
                    (assoc row :x (+ (:x row) (* i (+ (:width badge-size) 8))) :width (:width badge-size))))}))

;; ---------------------------------------------------------------------------
;; Rendering

(defn- color-pair [tok color theme]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(defn- title-lines
  "The title laid out in `width`, as a one-paragraph object."
  [object font width]
  (render/lay-out (assoc-in object [:data :content]
                            {(or (some-> (title-entry object) key) :title)
                             {:tag :p :idx "12" :content (let [t (title-of object)] (if (seq t) [t] []))}})
                  font width))

(defn- visible-lines
  "The lines of `laid-out` whose baseline is in the rect (the engine leaves
  out the rest), the last cut short with an ellipsis when some are left out.
  Original: SPc with OPc."
  [laid-out top bottom font]
  (let [base (layout/baseline font)
        count-lines (fn [block] (count (:lines block)))
        total (reduce + (map count-lines laid-out))]
    (loop [blocks laid-out y top out [] shown 0]
      (if-let [block (first blocks)]
        (let [fit (loop [lines (:lines block) y y kept []]
                    (if-let [line (first lines)]
                      (if (<= (+ y base) bottom) (recur (rest lines) (+ y (:height line)) (conj kept line)) kept)
                      kept))
              block' (assoc block :lines fit)]
          (recur (rest blocks) (+ y (layout/lines-height (:lines block))) (conj out block') (+ shown (count fit))))
        (let [cut? (< shown total)]
          (if (and cut? (seq out))
            (let [b (last out)
                  line (last (:lines b))
                  run (last (:runs line))]
              (if run
                (conj (pop out)
                      (assoc b :lines (conj (pop (:lines b))
                                            (assoc line :runs (conj (pop (:runs line))
                                                                    (update run :text #(str (subs % 0 (max 0 (- (count %) 5))) "…")))))))
                out))
            out))))))

(defn text-rect-of
  "The rect of the text in a note of `rect`: the rect less its padding."
  [object rect]
  (let [{:keys [top right bottom left]} (:pad (size-info object))]
    {:x (+ (:x rect) left) :y (+ (:y rect) top)
     :width (- (:width rect) left right) :height (- (:height rect) top bottom)}))

(defn note-rect
  "The rect of `object`: as wide as its size makes it (as the stack in a stack),
  as tall as its size makes it, or, while it is `input?`, as tall as its text
  needs, in whole `grid` steps. Original: yqf (with vqf and JPc)."
  [object {:keys [input? grid-size]}]
  (let [{:keys [min pad line font]} (size-info object)
        r (get-in object [:data :rect])
        width (if (in-stack? object) (or (:width r) (:width min)) (:width min))
        height (:height min)]
    (if input?
      (let [text-w (- width (:left pad) (:right pad))
            text-h (reduce + (map (comp layout/lines-height :lines) (title-lines object font text-w)))
            overflow (- text-h (- height (:top pad) (:bottom pad)))
            grid (or grid-size 12)]
        (assoc r :width width
               :height (if (pos? overflow)
                         (* grid (js/Math.ceil (/ (+ height overflow) grid)))
                         height)))
      (assoc r :width width :height height))))

(defn- render-tile
  "The tile and its title, for `object` with a rect to start from."
  [object {:keys [theme] :as ctx}]
  (let [rect (note-rect object (select-keys ctx [:input? :grid-size]))
        object (assoc-in object [:data :rect] rect)
        {:keys [font]} (size-info object)
        text-rect (text-rect-of object rect)
        [bg-tok bg] (color-pair :card-bg (color object) theme)
        text-col (color-pair :card-text (color object) theme)
        laid-out (visible-lines (title-lines object font (:width text-rect))
                                (:y text-rect) (+ (:y text-rect) (:height text-rect)) font)
        tx (:x text-rect)]
    (-> object
        (assoc-in [:data :text-rect] text-rect)
        (assoc-in [:data :gfx]
                  [:g
                   [:rect {:x (:x rect) :y (:y rect) :width (:width rect) :height (:height rect) :rx 2 :ry 2
                           :data-fill bg-tok :fill bg}]
                   [:g (render/text-gfx laid-out (:y text-rect) font (constantly tx) text-col) nil]]))))

(defn render-note
  "`object` with its rect, text rect and :gfx made: the tile in the :card-bg
  color with its title in :card-text. A note in a stack that has no rect yet
  has nothing drawn. One with no rect at all starts at the middle of the
  visible part of the board. Original: zqf (with yqf and XPc)."
  [object ctx]
  (let [object (assoc-in object [:data :text] (title-text object))
        has-rect? (some? (get-in object [:data :rect]))]
    (cond
      ;; A note past its stack's slots is not drawn; the stack shows it in its panel.
      (get-in object [:data :overflow?])
      (let [{:keys [x y]} (get-in object [:data :rect])]
        (-> object (assoc-in [:data :rect] {:x x :y y :width 0 :height 0}) (update :data dissoc :gfx :text-rect)))
      (and (in-stack? object) (not has-rect?)) (update object :data dissoc :gfx)
      has-rect? (render-tile object ctx)
      :else (let [{:keys [x y width height] :or {x 0 y 0 width 0 height 0}} (:visible-rect ctx)
                  {w :width h :height} (min-size object)]
              (render-tile (assoc-in object [:data :rect] {:x (- (+ x (/ width 2)) (/ w 2)) :y (- (+ y (/ height 2)) (/ h 2))
                                                           :width w :height h})
                           ctx)))))
