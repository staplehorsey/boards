(ns board.object.render
  "Rendering an object's :gfx (and the text rects it lays out) from its data.
  Original: the render-object multimethod ($W.eL) and its per-type renderers
  (sticky n2d, shape tUe, text …; main.js:461469, 469112, 469571), which lay
  text out with the original's text engine (zO/hicmap). This reproduces their
  output for paragraphs and lists of marked and linked text.
  The wireframe components, annotation and table render in
  board.wireframe.element.* and board.table.render.
  The other types render where they live: the groups' (Twg: their rect is their
  children's) in board.group.state.upd, the icons' in board.icon.object, and the
  sequence diagram's, tasks', stacks', notes', links', attachments' and
  freehand's in their own namespaces, the code object's (y1f) in board.code.state.
  The legacy :image type is an :attachment here."
  (:require ["/geom/unipath.js" :as unipath]
            [board.object.model :as object-model]
            [board.frame.model :as frame]
            [board.text.layout :as layout]
            [board.text.syntax :as syntax]
            [clojure.string :as str]
            [editor.core.model.nodes :as nodes]
            [geom.paper :as paper]
            [items.model :as items-model]
            [red.color]
            [theme.model.token :as token]
            [uni.flow :as flow]))

(def object-type object-model/object-type)

;; ---------------------------------------------------------------------------
;; Icons from the icon library (icon.state)

(defn match-icon
  "Where to draw icon `icon-name` from at `size` in `deco` (:multicolor, :fill or :outline):
  {:icon-name :icon-type :source-size :partition :partition-url}, nil while the icon
  index isn't loaded or has no such icon. Original: match-icon (gU)."
  [icon-name size deco]
  (when (seq icon-name)
    ;; (icon.state requires the placeholder, which requires this namespace.)
    (flow/sub @flow/app-db (keyword "icon.state" "match-icon") icon-name {:size size :deco deco})))

(defn icon-gfx
  "An icon as an <svg> naming the icon and its partition, which the canvas draws from the
  library once it has loaded (board.canvas.draw/svg-icon), at `x` `y`, `size` wide.
  `color` is the [token css] its glyph takes: not for multicolor icons, whose colors are
  their own. `match` is from `match-icon`. Original: QZ."
  [{:keys [icon-name icon-type source-size partition]} {:keys [x y size id color]}]
  (let [[tok css] (when (#{"g" "o"} icon-type) color)]
    [:g (when (or x y) {:transform (str "translate(" (or x 0) " " (or y 0) ")")})
     [:svg (cond-> {:id (str "s" id) :width size :height size :viewBox (str "0 0 " source-size " " source-size)
                    :data-icon-name icon-name :data-icon-partition partition}
             css (assoc :data-icon-color css :data-fill tok))]]))

(defn color-of
  "The light-mode color of token `tok` for `color`, with its token string."
  [theme tok color]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(defn- blocks
  "Content blocks in document order."
  [object]
  (sort-by (comp str :idx val) (get-in object [:data :content])))

(defn- strike-through
  "The line through a struck run across the middle of its line, as thick as
  its text size's decorations. Original: NOm (board.editor.gfx.render)."
  [x width line-top lh font-size [data-fill fill]]
  (let [t (:thickness (layout/size-metrics font-size))]
    [:rect {:class :line-through :x x :y (+ line-top (/ lh 2) (/ t 2)) :width width :height t
            :data-fill data-fill :fill fill :hover-props {}}]))

(defn- rounded-rect-d
  "SVG path data of a rect with corners of radius `r` (`rl` on the left and `rr` on the right
  when given: a box split over lines is round only where it starts and ends), as the text engine
  draws element backgrounds. Original: DZc (with its first corner a line)."
  ([x0 y0 x1 y1 r] (rounded-rect-d x0 y0 x1 y1 r r))
  ([x0 y0 x1 y1 rl rr]
   (let [p (fn [x y] (str x " " y " "))
         hl (/ rl 2) hr (/ rr 2)]
     (str "M " (p (- x1 rr) y0) "L " (p x1 (+ y0 rr))
          "L " (p x1 (- y1 rr)) "C " (p x1 (- y1 hr)) " " (p (- x1 hr) y1) " " (p (- x1 rr) y1)
          "L " (p (- x1 rr) y1) "L " (p (+ x0 rl) y1) "C " (p (+ x0 hl) y1) " " (p x0 (- y1 hl)) " " (p x0 (- y1 rl))
          "L " (p x0 (- y1 rl)) "L " (p x0 (+ y0 rl)) "C " (p x0 (+ y0 hl)) " " (p (+ x0 hl) y0) " " (p (+ x0 rl) y0)
          "L " (p (+ x0 rl) y0) "L " (p (- x1 rr) y0) "C " (p (- x1 hr) y0) " " (p x1 (+ y0 hr)) " " (p x1 (+ y0 rr))
          "L " (p x1 (+ y0 rr)) "z"))))

(defn- color-name [tok] (second (str/split tok #"/")))

(defn- ref-href
  "Where a mention's link goes: the item it names, by its address."
  [{:keys [item-id item-slug]}]
  (when-let [slug (or item-slug
                      (some-> item-id (as-> id (flow/sub @flow/app-db (keyword "items.state" "item") id)) items-model/item-slug))]
    (str js/location.origin "/" slug)))

(defn- run-background
  "The box behind inline code (its border and its fill) or highlighted text.
  Original: cUc, drawing the elements' CSS backgrounds (yD)."
  [{:keys [marks lpad rpad ids]} block-key ms x width y font-size data-fill]
  (cond
    (contains? ms :code)
    (let [c (* 0.85 font-size)
          x1 (- (+ x width) 1)
          y0 (- y (js/Math.round (* 0.9586 c)) 3)
          y1 (+ y (js/Math.round (* 0.2614 c)) 3)
          inner (rounded-rect-d (inc x) (inc y0) (dec x1) (dec y1) 1)]
      [:g [:g [:path {:d (str (rounded-rect-d x y0 x1 y1 2) " " inner) :fill-rule "evenodd"
                      :data-fill (str "code-border/" (color-name data-fill)) :fill "oklch(0% 0 248 / 10%)"}]
           [:path {:d inner :hover-props nil
                   :data-fill (str "code-bg/" (color-name data-fill)) :fill "oklch(90% 0.014 248 / 50%)"}]]])
    ;; A mention (:ref): a chip behind the name, with the icon of the item. Original: the
    ;; :ref element's CSS background (Izh).
    (contains? ms :ref)
    (let [top (- y (js/Math.round (* 0.8148 font-size)))
          {:keys [icon pad]} (layout/ref-metrics font-size)
          color (color-name data-fill)
          [_ attrs] (some #(when (= :ref (nodes/mark-key %)) %) marks)
          d (rounded-rect-d x top (+ x width) (+ y (js/Math.round (* 0.1852 font-size))) (if lpad 4 0) (if rpad 4 0))]
      [:g [:g [:a {:id (str block-key "-" (first ids)) :href (ref-href attrs)}
               [:g nil [:path {:d d :hover-props {:data-fill "ref-bg-neutral" :fill "#FFFFFF"}
                               :data-fill (str "ref-bg-neutral/" color "/0.7") :fill "rgba(255,255,255,0.7)"}]]]
           (when lpad
             [:ref-icon {:item-id (:item-id attrs) :x (+ x pad) :y (+ top (/ (- font-size icon) 2)) :size icon
                         :data-fill (str "icon/" color) :color-name color}])
           nil]])
    (contains? ms :highlight)
    [:g [:g nil [:path {:d (rounded-rect-d x (- y (js/Math.round (* 0.8148 font-size))) (+ x width)
                                           (+ y (js/Math.round (* 0.1852 font-size))) 0)
                        :hover-props nil
                        :data-fill (str "highlight-bg/" (color-name data-fill)) :fill "oklch(84% 0.141306 89 / 35%)"}]]]))

(defn text-colors
  "A text color [token css] with the colors that go with it: links (their
  text, underline and hovered underline), checkboxes, and done checklist
  items. On a monochrome theme (sticky notes, filled shapes) links are the
  text color faded, on others the link color. Original: the link and
  checklist styles of the editor themes."
  [theme color [tok css] & {:keys [monochrome?]}]
  (let [at (fn [t a] [(str (token/token-str t color) (when a (str "/" a)))
                      (cond-> (token/token->csscol t color theme :light) a (red.color/with-alpha a))])]
    [tok css (merge {:ref-link (at :text-link nil)
                     :syntax (into {} (for [c ["comment" "punctuation" "symbol" "string" "operator" "keyword" "function" "variable"]]
                                        [c (at (keyword (str "syntax-" c)) nil)]))}
                    (if monochrome?
                      {:link (at :text 0.7) :underline (at :text 0.3) :underline-hover (at :text 0.5)
                       :checkbox (at :text nil)}
                      {:link (at :text-link nil) :underline (at :text-link 0.35) :underline-hover (at :text-link 0.55)
                       :checkbox (at :text-link nil)})
                    (if monochrome?
                      {:done-box (at :text 0.5) :done-text (at :text 0.5)}
                      {:done-box (at :checklist-done 0.4) :done-text (at :checklist-done 0.5)}))]))

(defmulti text-token
  "The token string of the color `object`'s text is drawn in (\"text/white\"),
  also while it has no text yet: the editor takes it, in the color mode in
  effect, for its text and its placeholder. nil where the drawing has to say
  (board.editor.views walks it). Original: text-fill-attrs (vL)."
  (fn [object] (get-in object [:data :object-type])))

(defmethod text-token :default [_] nil)
(defmethod text-token :shape [object]
  (token/token-str :text (get-in object [:data :style :color] :white)))
(defmethod text-token :simple-note [object]
  (token/token-str :sticky-text (get-in object [:data :style :color] :dark-purple)))
(defmethod text-token :text [object]
  (token/token-str :text-col (get-in object [:data :style :color] :default)))
(defmethod text-token :mindmap [_] (token/token-str :text :white))
;; A card or a note being edited is an input of its color. Original: editor-text-color (fRg)
;; for :task and :note.
(doseq [t [:task :note]]
  (defmethod text-token t [object]
    (token/token-str :card-input-text (get-in object [:data :style :color] :blue))))
(defmethod text-token :connector [object]
  (let [text-color (get-in object [:data :style :text-color] :default)]
    (if (= :default text-color)
      (token/token-str :text (get-in object [:data :style :color] :silver))
      (token/token-str :text-col text-color))))

(defn- underline
  "A link's underline, 2px thick under the baseline. Original: NOm."
  [x width y {[utok ucol] :underline [htok hcol] :underline-hover}]
  [:rect {:class :underline :x x :y (+ y 1) :width width :height 2 :data-fill utok :fill ucol
          :hover-props {:data-fill htok :fill hcol}}])

(defn- run-gfx
  "One run of text: its background, decorations and text, in a group for
  each of its marks (the innermost mark's group outermost; a link's is the
  link). Original: the :text element-gfx (board.editor.gfx.render) and
  mark-container-fn (OOm)."
  [{:keys [text marks ids width lpad] :as run} block-key x y line-top lh font-size [data-fill fill links :as col] done?]
  (let [ms (set (map nodes/mark-key marks))
        link? (and (contains? ms :a) links)
        [data-fill fill] (cond done? (:done-text links)
                               (contains? ms :ref) (:ref-link links ["mention-text/default" "oklch(55% 0.17 301)"])
                               link? (:link links)
                               (:syntax run) (get-in links [:syntax (:syntax run)] [data-fill fill])
                               :else [data-fill fill])
        decorations (remove nil? [(when (contains? ms :s) (strike-through x width line-top lh font-size [data-fill fill]))
                                  (when link? (underline x width y links))])
        run [:g (run-background run block-key ms x width y font-size data-fill)
             ;; A done item's line through comes first (its block style), then the
             ;; marks' decorations.
             (cond done? (into [:g (strike-through x width line-top lh font-size [data-fill fill])] decorations)
                   (seq decorations) (into [:g nil] decorations))
             [:text {:hover-props {} :data-fill data-fill :fill fill}
              [:tspan (cond
                        (:mono? layout/*style*)
                        {:x x :y y :font-family layout/code-font-family :font-size font-size
                         :font-style :normal :font-weight :normal}
                        (contains? ms :code)
                        {:x (+ x (:left layout/code-padding)) :y y :font-family layout/code-font-family :font-size (* font-size 0.85)
                         :font-style :normal :font-weight :normal}
                        :else
                        {:x (+ x (or lpad 0)) :y y :font-family layout/font-family :font-size font-size
                         :font-style (if (contains? ms :i) :italic :normal)
                         :font-weight (cond (:title? layout/*style*) (or (:title-weight layout/*style*) 700)
                                           (or (contains? ms :b) (:bold? layout/*style*)) :bold
                                           :else :normal)})
               text]]]]
    (reduce (fn [g [mark id]]
              (if (= :a (nodes/mark-key mark))
                [:a {:id (str block-key "-" id) :href (:href (second mark))} g]
                [:g {:id (str block-key "-" id)} g]))
            run (map vector marks ids))))

(defn- text-line
  "Original: the per-line hiccup of the text engine: the line's runs, each
  marked run in groups with ids from its block's key (a list item's runs in
  a group of their own)."
  [{:keys [runs idx tag checked?]} x y line-top font-size fill]
  (let [block-key (str idx)
        lh (or (:lh layout/*style*) (layout/line-height font-size))
        runs-gfx (map #(run-gfx % block-key (+ x (:x %)) y line-top lh font-size fill (and (= :checklist tag) checked?)) runs)]
    (if (#{:ul :ol :checklist} tag)
      [:g (into [:g] runs-gfx)]
      (into [:g] runs-gfx))))

(def ^:private list-tags #{:ul :ol :checklist})

(def ^:private checkmark-d
  "The tick in a done checklist item's box (an 18px icon)."
  "M7.05246 12.703L4.71542 10.6327C4.32275 10.2848 4.26832 9.69092 4.59149 9.27785C4.94407 8.82589 5.60426 8.76563 6.03313 9.14566L7.64267 10.5715L11.8624 5.36868C12.2043 4.94686 12.8205 4.87688 13.2479 5.21123C13.6867 5.55432 13.7589 6.18998 13.4082 6.62249L8.53443 12.632C8.19279 13.0529 7.57658 13.1229 7.14892 12.7895C7.11442 12.7623 7.08235 12.7331 7.05246 12.703Z")

(defn- list-marker
  "What goes before a list block's first line, `text-x` being where its
  text starts: a bullet (round, hollow or square by nesting level), its
  number or a checkbox. Original: Y1b (bullets), f2b (checkboxes) and the
  ordered list counter of the text engine."
  [{:keys [tag number level checked?]} text-x y font-size [tok col colors]]
  (let [{:keys [lh spacing checkmark check-border check-radius bullet]} (layout/size-metrics font-size)
        base (layout/baseline font-size)]
    (case tag
      :ul (let [b (dec bullet)
                attrs {:x (+ text-x (js/Math.round (* -0.5 (+ spacing b))) -0.5)
                       :y (+ y (js/Math.round (* 0.5 (- lh b))) -0.5) :width b :height b
                       :data-stroke tok :stroke col :stroke-width 1}]
            [:rect (case (mod level 3)
                     0 (assoc attrs :rx (/ b 2) :data-fill tok :fill col)
                     1 (assoc attrs :rx (/ b 2) :fill "rgba(0,0,0,0)")
                     (assoc attrs :rx nil :data-fill tok :fill col))])
      :ol [:text {:data-fill tok :fill col :font-family layout/font-family :font-size font-size :font-style :normal
                  :font-weight :normal :text-anchor :end :x (- text-x 8) :y (+ y base)}
           (str (or number 1) ".")]
      :checklist (let [x (- text-x (* 0.5 spacing) (* 0.5 checkmark))
                       top (+ y (* 0.5 lh) (* -0.5 checkmark))
                       [stok scol] (:checkbox colors [tok col])]
                   (if checked?
                     (let [[dtok dcol] (:done-box colors)]
                       [:g
                        [:rect {:x x :y top :height checkmark :width checkmark :rx check-radius :data-fill dtok :fill dcol}]
                        [:svg {:x x :y top :height checkmark :width checkmark :view-box "0 0 18 18"}
                         [:path {:fill "#FFFFFF" :d checkmark-d}]]])
                     [:g
                      [:rect {:fill "rgba(0,0,0,0)" :width (- checkmark (* 2 check-border)) :height (- checkmark (* 2 check-border))
                              :x (+ x check-border) :y (+ top check-border)}]
                      [:rect {:data-stroke stok :fill :none
                              :height (- checkmark check-border) :width (- checkmark check-border)
                              :rx (- check-radius (/ check-border 2)) :ry (- check-radius (/ check-border 2))
                              :stroke scol :stroke-width check-border
                              :x (+ x (/ check-border 2)) :y (+ top (/ check-border 2))}]]))
      nil)))

(defn- group-items
  "List items (with their :gfx) at nesting `level` and deeper: deeper runs
  of items go in a group of their own, as the editor nests their lists."
  [items level]
  (loop [out [] items items]
    (if-let [it (first items)]
      (if (> (:level it) level)
        (let [[deeper more] (split-with #(> (:level %) level) items)]
          (recur (conj out (into [:g] (group-items deeper (inc level)))) more))
        (recur (conj out (:gfx it)) (rest items)))
      out)))

(def ^:dynamic *code-box*
  "Bound to {:width w} while a code object is drawn: its code blocks' box is as wide as the object,
  drawn over the canvas color. (Elsewhere a box is as wide as its code.)"
  nil)

(defn code-gutter
  "The line numbers' room beside code at `font-size` px (the code's, 0.85 of the text's) in a run of
  `lines` blocks: {:width (to the rule), :pad (to the text), :x (of the numbers' middle)}, as the original
  makes them: two characters (three from 100 lines) and a character's width around, in whole units.
  Original: xxc and its pad (main.js:209044, 490091)."
  [font-size lines]
  (let [c (* 0.6 font-size)
        a (js/Math.round (/ c 2))
        width (js/Math.round (+ a a (* (max 2 (count (str lines))) c)))]
    {:width width :pad (+ width a) :x (/ width 2)}))

(defn text-gfx
  "[:g.content …] for laid-out blocks (see `lay-out`); `line-x` gives a
  line's x, lines start at `top`; `fill` is a color or a function of a
  block's color. Paragraphs are in a group each,
  consecutive list blocks of one kind in one group, nested by level."
  [laid-out top font-size line-x fill]
  (let [items (second
               (reduce (fn [[y out] {:keys [lines tag indent style] :as b}]
                         (let [tops (reductions + y (map :height lines))
                               fill (if (fn? fill) (fill b) fill)
                               bfs (or (:font-size style) font-size)
                               base (layout/style-baseline (or style (layout/block-style tag font-size)) bfs)
                               lines-gfx (binding [layout/*style* style]
                                           (doall
                                            (map (fn [line line-top]
                                                   (text-line line (+ (line-x line) indent) (+ line-top (:pad-top line 0) base)
                                                              line-top bfs fill))
                                                 lines tops)))]
                           [(+ y (layout/lines-height lines))
                            (conj out (assoc b :top y
                                             :gfx (let [g (if-let [m (list-marker b (+ (line-x (first lines)) indent) y font-size fill)]
                                                            [:g m (into [:g] lines-gfx)]
                                                            (into [:g] lines-gfx))]
                                                    ;; Headings and code lines sit one or two groups deeper.
                                                    (case tag
                                                      (:h1 :h2 :h3) [:g g]
                                                      :code-block [:g (when-let [{:keys [x n]} (:gutter b)]
                                                                        [:text {:x (+ (line-x (first lines)) x) :y (+ y (:pad-top (first lines) 0) base)
                                                                                :font-size bfs :font-family layout/code-font-family
                                                                                :text-anchor :middle :data-fill "code-line-number/default"
                                                                                :fill "oklch(0% 0 248 / 30%)"}
                                                                         (str n)])
                                                                    [:g g]]
                                                      g))))]))
                       [top []]
                       laid-out))
        code-box (fn [run]
                   ;; A run of code blocks in one box. Original: the code block
                   ;; group's background (code-bg, code-border), and the rule of the line numbers.
                   (let [first-line (first (:lines (first run)))
                         x (line-x first-line)
                         pad (or (:pad (:gutter (first run))) (:x layout/code-block-padding))
                         w (or (:width *code-box*)
                               (+ pad (js/Math.ceil (reduce max 0 (mapcat #(map :width (:lines %)) run)))))
                         top (:top (first run))
                         h (reduce + 0 (mapcat #(map :height (:lines %)) run))
                         gutter (:gutter (first run))]
                     (-> [:g]
                         (cond-> *code-box*
                           (conj [:rect {:x (+ x 0.5) :y (+ top 0.5) :width (dec w) :height (dec h) :rx 3.5 :ry 3.5
                                         :data-fill "canvas/canvas" :fill "#F0F4F7"}]))
                         (conj [:rect {:x (+ x 0.5) :y (+ top 0.5) :width (dec w) :height (dec h) :rx 3.5 :ry 3.5
                                       :data-fill "code-bg/default" :fill "oklch(90% 0.014 248 / 50%)"
                                       :data-stroke "code-border/default" :stroke "oklch(0% 0 248 / 10%)" :stroke-width 1}])
                         (cond-> gutter
                           (conj [:line {:stroke-width 1 :x1 (+ x (:width gutter) 0.5) :y1 top :x2 (+ x (:width gutter) 0.5) :y2 (+ top h)
                                         :data-stroke "code-border/default" :stroke "oklch(0% 0 248 / 10%)"}]))
                         (into (map :gfx run)))))]
    (into [:g.content]
          (mapcat (fn [run]
                    (cond
                      (list-tags (:tag (first run))) [(into [:g] (group-items run 0))]
                      (= :code-block (:tag (first run))) [(code-box run)]
                      :else (map (fn [b] [:g (:gfx b)]) run))))
          (partition-by (fn [b] (if (#{:ul :ol :checklist :code-block} (:tag b)) (:tag b) (gensym))) items))))

(defn code-line-tokens
  "The syntax tokens of each code block of `bs` ([[id block] …] in order):
  {block-id [token …]}, the tokens of its line, found by highlighting the
  text of each run of code blocks as one. Original: code-group-highlighting."
  [bs]
  (into {}
        (mapcat (fn [run]
                  (when (= :code-block (:tag (second (first run))))
                    (let [text (str/join "\n" (map (comp layout/block-text second) run))
                          syntax (:syntax (second (first run)) :auto)
                          lines (syntax/tokens text syntax)]
                      (when (= (count lines) (count run))
                        (map (fn [[id _] ts] [id ts]) run lines))))))
        (partition-by (fn [[_ b]] (if (= :code-block (:tag b)) :code (gensym))) bs)))

(defn syntax-colors
  "The css color of each syntax category for text drawn on `color` in `theme`:
  {\"symbol\" css …}."
  [theme color]
  (into {} (for [[c [_ css]] (:syntax (nth (text-colors theme color ["text" "text"]) 2))] [c css])))

(defn- highlighted-lines
  "`lines` (the one line of a code block) with its runs split at the syntax
  `tokens`: each token a run of its own, with the colors of its category, the
  text between them default. Only for a block that did not wrap."
  [lines tokens font-size]
  (if (or (empty? tokens) (not= 1 (count lines)))
    lines
    (let [line (first lines)
          text (:text line)
          pieces (loop [pos 0 [t & more :as ts] tokens out []]
                   (cond
                     (and (nil? t) (< pos (count text))) (conj out {:text (subs text pos)})
                     (nil? t) out
                     (< pos (:start t)) (recur (:start t) ts (conj out {:text (subs text pos (:start t))}))
                     :else (recur (:end t) more (conj out {:text (subs text (:start t) (min (:end t) (count text))) :token t}))))
          [_ runs _] (reduce (fn [[x out n] {:keys [text token]}]
                               (let [w (layout/measure text font-size)]
                                 [(+ x w)
                                  (conj out (cond-> {:text text :marks [] :ids [] :x x :width w}
                                              token (assoc :marks [[:syntax]] :ids [n]
                                                           :syntax (str/replace (:color token) "color-prs-" ""))))
                                  (if token (inc n) n)]))
                             [0 [] 1] pieces)]
      [(assoc line :runs runs)])))

(defn- pad-code-groups
  "`laid-out` with the first line of each run of code blocks given the top
  padding of their box and the last the bottom padding (in their heights)."
  [laid-out]
  (let [v (vec laid-out)
        code? #(= :code-block (:tag %))
        pad (:y layout/code-block-padding)]
    (vec (map-indexed
          (fn [i b]
            (if-not (code? b)
              b
              (cond-> b
                (not (and (pos? i) (code? (v (dec i)))))
                (update-in [:lines 0] #(-> % (update :height + pad) (assoc :pad-top pad)))
                (not (and (< (inc i) (count v)) (code? (v (inc i)))))
                (update-in [:lines (dec (count (:lines b)))] #(update % :height + pad)))))
          v))))

(defn- code-gutters
  "The line numbers of the runs of code blocks of `bs` ([[id block] …]) that have them (the object
  says so, or the first block of the run): {block-id {:width :pad :x :n}}, n the number of the block in
  its run. Original: wxc and the group's line count (Oy)."
  [bs object font-size]
  (into {}
        (mapcat (fn [run]
                  (when (and (= :code-block (:tag (second (first run))))
                             (or (get-in object [:data :line-numbers?]) (:line-numbers? (second (first run)))))
                    (let [g (code-gutter (:font-size (layout/block-style :code-block font-size)) (count run))]
                      (map-indexed (fn [i [id _]] [id (assoc g :n (inc i))]) run)))))
        (partition-by (fn [[_ b]] (if (= :code-block (:tag b)) :code (gensym))) bs)))

(defn lay-out
  "The blocks of `object` laid out: [{:id :tag :level :indent :number
  :lines}], :indent being how far the text is indented (in px). Numbered
  blocks count up through each run of them at their level."
  [object font-size max-width]
  (let [spacing (:spacing (layout/size-metrics font-size))
        bs (blocks object)
        numbers (peek (reduce (fn [[counters prev out] [id b]]
                                  (let [level (:indent b 0)]
                                    (if (= :ol (:tag b))
                                      (let [counters (if (= :ol (:tag prev)) counters [])
                                            counters (vec (take (inc level) (concat counters (repeat 0))))
                                            counters (update counters level inc)]
                                        [counters b (assoc out id (nth counters level))])
                                      [[] b out])))
                                [[] nil {}] bs))]
    (pad-code-groups
     (for [gutters [(code-gutters bs object font-size)]
           [id block] bs
           :let [tokens (get (code-line-tokens bs) id)
                 gutter (get gutters id)
                 level (:indent block 0)
                 tag (:tag block)
                 code? (= :code-block tag)
                 style (layout/block-style tag font-size)
                 indent (if code?
                          (or (:pad gutter) (:x layout/code-block-padding))
                          (* spacing (+ level (if (list-tags tag) 1 0))))]]
       {:id id :tag tag :level level :indent indent :number (numbers id) :checked? (:checked? block)
        :style style :gutter gutter
        :lines (mapv #(cond-> (assoc % :idx (:idx block) :tag tag :indent indent :checked? (:checked? block) :style style)
                        ;; The room after a code line, inside its box.
                        code? (update :width + (:x layout/code-block-padding)))
                     (binding [layout/*style* style]
                       (cond-> (layout/lay-out-block (:content block) (:font-size style)
                                                     (some-> max-width (- indent (if code? (:x layout/code-block-padding) 0))))
                         tokens (highlighted-lines tokens (:font-size style)))))}))))

(defn has-text? [object] (some (comp seq layout/block-text val) (get-in object [:data :content])))

(defmulti render-object
  "`object` with :gfx and text rects rendered. `ctx` is {:theme :user-id}."
  (fn [object _ctx] (object-type object)))

(defmethod render-object :default [object _] object)

;; ---------------------------------------------------------------------------
;; Sticky notes

(def sticky-font-sizes {:xs 13 :s 15 :m 18 :l0 21 :l1 27 :l2 22})

(def ^:private sticky-sizes "Smallest first. Original: mxb." [:xs :s :m :l0 :l1 :l2])

(defn- sticky-pad
  "Padding grows with the note (6% of its width, 4 to 20px); an autosized
  note pads as at 240px. Original: the :simple-note padding (mL)."
  [object]
  (-> (* 0.06 (if (get-in object [:data :autosize]) 240 (get-in object [:data :rect :width]))) js/Math.ceil (max 4) (min 20)))

(defn- autosize-text
  "`object` with the largest text size its text fits in at (from :l1, or
  :l2 for a note 350px wide or more): a size smaller while the text runs
  past the bottom of the note. Original: n2d with k2d."
  [object]
  (let [{:keys [width height]} (get-in object [:data :rect])
        autosize? (get-in object [:data :autosize])
        pad (sticky-pad object)
        box-w (- (if autosize? 240 (max width 48)) (* 2 pad))
        box-h (- (if autosize? 240 (max height 48)) (* 2 pad))
        fits? (fn [size]
                (<= (reduce + (map (comp layout/lines-height :lines) (lay-out object (sticky-font-sizes size) box-w)))
                    box-h))
        start (if (or autosize? (< width 350)) :l1 :l2)
        size (loop [size start]
               (let [smaller (last (take-while #(not= % size) sticky-sizes))]
                 (if (and smaller (not (fits? size))) (recur smaller) size)))]
    (assoc-in object [:data :style :font-size] size)))

(defn- link-hitboxes
  "The boxes of the links on `lines` (starting at `x`, `top`): clicking
  one opens it. Original: the :a element's hitbox of the text engine."
  [lines x top font-size & [block-id]]
  (let [base (layout/baseline font-size)
        ascent (js/Math.round (* 0.8148 font-size))]
    (second
     (reduce (fn [[y out] {:keys [runs idx height]}]
               [(+ y height)
                (into out (for [{:keys [marks ids] :as run} runs
                                :let [[link id] (some (fn [[m id]] (when (#{:a :ref} (nodes/mark-key m)) [m id])) (map vector marks ids))]
                                :when link]
                            {:box {:x (+ x (:x run)) :y (- (+ y base) ascent) :width (:width run) :height font-size}
                             :element (cond-> (if (= :ref (nodes/mark-key link))
                                                ;; A mention: a click opens the item it names.
                                                (let [{:keys [user-id team-id item-id]} (second link)]
                                                  (cond-> {:id (str idx "-" id) :tag :ref}
                                                    user-id (assoc :user-id user-id)
                                                    team-id (assoc :team-id team-id)
                                                    item-id (assoc :item-id item-id)))
                                                {:id (str idx "-" id) :tag :a
                                                 :href (:href (second link))})
                                        block-id (assoc :block-id block-id))}))])
             [top []] lines))))

(declare render-sticky)

(defmethod render-object :simple-note [object ctx]
  (render-sticky (cond-> object (get-in object [:data :style :autosize-text?]) autosize-text) ctx))

(defn- render-sticky [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :dark-purple)
        font-size (get sticky-font-sizes (get-in object [:data :style :font-size] :l1) 27)
        [fill-tok fill] (color-of theme :sticky-fill color)
        [_ outline :as outline-col] (color-of theme :sticky-outline color)
        text-col (text-colors theme color (color-of theme :sticky-text color) :monochrome? true)
        pad (sticky-pad object)
        laid-out (lay-out object font-size (- width (* 2 pad)))
        lh (layout/line-height font-size)
        tx (+ x pad)
        ty (+ y pad)
        block-w (fn [lines] (+ (:indent (first lines) 0) (layout/text-width lines)))
        text-rect {:x tx :y ty :width (reduce max 0 (map (comp block-w :lines) laid-out))
                   :height (reduce + (map (comp layout/lines-height :lines) laid-out))}
        author (get-in object [:data :author-id])
        show-author? (and (get-in object [:data :style :show-author?]) author (has-text? object))]
    (-> object
        (assoc-in [:data :text-rect] text-rect)
        ;; A checklist block's box is a hitbox (clicking it checks the item,
        ;; board.canvas.events/hitbox-mouse-up).
        (assoc-in [:data :hitboxes]
                  (some->> (second (reduce (fn [[y out] {:keys [id lines tag indent]}]
                                             [(+ y (layout/lines-height lines))
                                              (-> out
                                                  (cond->
                                                    (= :checklist tag)
                                                    (conj (let [{:keys [spacing checkmark]} (layout/size-metrics font-size)]
                                                            {:box {:x (- (+ tx indent) (* 0.5 spacing) (* 0.5 checkmark))
                                                                   :y (- (+ y (* 0.5 lh)) (* 0.5 checkmark))
                                                                   :width checkmark :height checkmark}
                                                             :element {:block-id id :id nil :tag :checklist}})))
                                                  (into (link-hitboxes lines (+ tx indent) y font-size)))])
                                           [ty []] laid-out))
                           seq
                           ;; Collected onto a list, the last first.
                           (into ())))
        (update-in [:data :content]
                   (fn [content]
                     (first
                      (reduce (fn [[content y] {:keys [id lines]}]
                                (let [h (layout/lines-height lines)
                                      indent (:indent (first lines) 0)
                                      r {:x tx :y y :width (block-w lines) :height h}]
                                  [(update content id assoc :rect r
                                           :text-rect {:x (+ tx indent) :y y :width (layout/text-width lines) :height h})
                                   (+ y h)]))
                              [content ty] laid-out))))
        (assoc-in [:data :gfx]
                  [:g
                   [:rect {:x x :y y :width width :height height :rx 2 :data-fill fill-tok :fill fill}]
                   [:rect {:x (+ x 0.5) :y (+ y 0.5) :width (dec width) :height (dec height) :rx 2 :fill "rgba(0,0,0,0)"
                           :data-stroke (first outline-col) :stroke outline}]
                   (when show-author?
                     [:g
                      [:avatar {:user-id author :x (+ x 10.5) :y (+ y height -30.5) :height 20 :width 20}]
                      [:author-name {:user-id author :x (+ x 34.5) :y (+ y height -20.5) :avatar-padding 10 :avatar-size 20
                                     :fade-fill fill :data-fill (first text-col) :fill (second text-col)}]])
                   (text-gfx laid-out ty font-size (constantly tx) text-col)])
        (update :data dissoc :content-rect)
        (assoc-in [:data :rect] r))))

;; ---------------------------------------------------------------------------
;; Shapes

;; Shape outlines are paper.js paths, stored with 5-decimal numbers.

(def ^:private kappa 0.5522847498)
(defn- r5 [v] (/ (js/Math.round (* v 100000)) 100000))

(defn- small? "Original: PTe." [{:keys [width height]}] (and (< width 40) (< height 40)))

(defn rounded-rect-path
  "A rect with corners of radius `r`, as paper.js builds it (Path.Rectangle
  with a radius)."
  [{:keys [x y width height]} r]
  (let [r (max 0 (min r (/ width 2) (/ height 2)))
        h (r5 (* r kappa))]
    (paper/path [[[(+ x r) y] [(- h) 0] [0 0]]
                 [[(+ x width (- r)) y] [0 0] [h 0]]
                 [[(+ x width) (+ y r)] [0 (- h)] [0 0]]
                 [[(+ x width) (+ y height (- r))] [0 0] [0 h]]
                 [[(+ x width (- r)) (+ y height)] [h 0] [0 0]]
                 [[(+ x r) (+ y height)] [0 0] [(- h) 0]]
                 [[x (+ y height (- r))] [0 h] [0 0]]
                 [[x (+ y r)] [0 0] [0 (- h)]]]
                true)))

(defn ellipse-path
  "An ellipse filling `rect`, from its right point clockwise (paper.js
  Path.Ellipse)."
  [{:keys [x y width height]}]
  (let [rx (/ width 2) ry (/ height 2) cx (+ x rx) cy (+ y ry)
        hx (r5 (* rx kappa)) hy (r5 (* ry kappa))]
    (paper/path [[[(+ cx rx) cy] [0 (- hy)] [0 hy]]
                 [[cx (+ cy ry)] [hx 0] [(- hx) 0]]
                 [[(- cx rx) cy] [0 hy] [0 (- hy)]]
                 [[cx (- cy ry)] [(- hx) 0] [hx 0]]]
                true)))

(defonce ^:private precise-paths
  ;; The full-precision Unipath behind a stored (rounded) path, which the
  ;; original draws its path data from.
  (js/WeakMap.))

(defn path-d
  "SVG path data of shape path `p`: from its full-precision Unipath when it
  has one, as the original draws it (toSVGPathData)."
  [p]
  (if-let [^js u (.get precise-paths p)]
    (.toSVGPathData u)
    (paper/path-data p 5)))

(defn- rounded-polygon-path
  "The closed polygon through `points` with each corner rounded by `r`.
  Original: roundCorners (krb) on Unipath."
  [points r]
  (let [^js u (.roundCorners (unipath/Unipath.fromPoints (into-array (map (fn [[x y]] #js {:x x :y y}) points)) true) r)
        p (paper/from-json (js/JSON.stringify (unipath/toPaperJSON u 5)))]
    (.set precise-paths p u)
    p))

(defmulti shape-path
  "The outline of a shape. Original: render-shape (VZ) per :shape-type."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod shape-path :default [object]
  (let [r (get-in object [:data :rect])] (rounded-rect-path r (if (small? r) 1.5 3))))

(defmethod shape-path :pill [object]
  (let [{:keys [width height] :as r} (get-in object [:data :rect])] (rounded-rect-path r (/ (min width height) 2))))

(defmethod shape-path :ellipse [object] (ellipse-path (get-in object [:data :rect])))

(defmethod shape-path :diamond [object]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        cx (+ x (/ width 2)) cy (+ y (/ height 2))]
    (rounded-polygon-path [[cx (+ y height)] [x cy] [cx y] [(+ x width) cy]] (if (small? r) 1.5 3))))

(defn- round-to-grid
  "`v` to the nearest multiple of `grid` (halfway goes up). Original: lK."
  [v grid]
  (let [lo (- v (mod v grid)) hi (+ lo grid)]
    (if (< (- v lo) (- hi v)) lo hi)))

(def ^:private shape-grid 12)

(defn- slant
  "How far a parallelogram's sides lean: the height over tan(`angle`),
  rounded to the grid unless the shape is small. Original: eUe."
  [{:keys [height] :as r} angle]
  (let [c (/ height (js/Math.tan (* angle (/ js/Math.PI 180))))]
    (if (small? r) c (round-to-grid c shape-grid))))

(defn- parallelogram-points
  "Original: gUe."
  [{:keys [x y width height] :as r} angle]
  (let [c (slant r angle) right (+ x width) bottom (+ y height)]
    (if (pos? c)
      [[(+ x c) y] [right y] [(- right c) bottom] [x bottom]]
      [[x y] [(+ right c) y] [right bottom] [(- x c) bottom]])))

;; Rotatable shapes are drawn in their unturned rect, then turned about its
;; centre (paper.js rotate on the polygon before rounding its corners).
(defn- angle-of [object] (get-in object [:data :angle] 0))

(defn- unturned
  "The rect a shape turned by `angle` (a multiple of 90) is drawn in."
  [{:keys [x y width height] :as r} angle]
  (if (#{90 270} (mod angle 360))
    (assoc r :width height :height width :x (- (+ x (/ width 2)) (/ height 2)) :y (- (+ y (/ height 2)) (/ width 2)))
    r))

(defn- turn-points [points angle {:keys [x y width height]}]
  (if (zero? (mod angle 360))
    points
    (let [cx (+ x (/ width 2)) cy (+ y (/ height 2))
          a (* angle (/ js/Math.PI 180)) c (js/Math.cos a) s (js/Math.sin a)
          ;; Exact quarter turns, as paper.js computes them.
          [c s] (case (mod angle 360) 90 [0 1] 180 [-1 0] 270 [0 -1] [c s])]
      (mapv (fn [[px py]] (let [dx (- px cx) dy (- py cy)] [(+ cx (- (* c dx) (* s dy))) (+ cy (* s dx) (* c dy))]))
            points))))

(defn- turn-path
  "`path`, drawn in the unturned rect, turned by `degrees` about its centre.
  Original: Tqb."
  [object path degrees]
  (let [r (get-in object [:data :rect])
        {:keys [x y width height]} (unturned r (angle-of object))]
    (if (zero? (mod degrees 360))
      path
      (paper/rotate path degrees (+ x (/ width 2)) (+ y (/ height 2))))))

(defn- unturned-object
  "`object` with its rect the unturned one shapes are drawn in."
  [object]
  (update-in object [:data :rect] unturned (angle-of object)))

(defn- turned-polygon
  "The rounded polygon of `points-fn` (given the unturned rect) turned by the
  shape's angle."
  [object points-fn]
  (let [r (get-in object [:data :rect])
        angle (angle-of object)
        u (unturned r angle)]
    (rounded-polygon-path (turn-points (points-fn u) angle r) (if (small? u) 1.5 3))))

(defmethod shape-path :parallelogram [object]
  (turned-polygon object #(parallelogram-points % 71.565)))

(defmethod shape-path :flipped-parallelogram [object]
  (turned-polygon object #(parallelogram-points % 108.435)))

(defmethod shape-path :triangle [object]
  (turned-polygon object (fn [{:keys [x y width height]}]
                           [[x (+ y height)] [(+ x (/ width 2)) y] [(+ x width) (+ y height)]])))

(defmethod shape-path :hexagon [object]
  (turned-polygon object (fn [{:keys [x y width height] :as r}]
                           (let [k (min (/ width (js/Math.tan (* 75.964 (/ js/Math.PI 180)))) (/ height 3))
                                 g (if (small? r) k (round-to-grid k shape-grid))
                                 cx (+ x (/ width 2)) right (+ x width) bottom (+ y height)]
                             [[right (- bottom g)] [cx bottom] [x (- bottom g)] [x (+ y g)] [cx y] [right (+ y g)]]))))

;; Trapezoids lean like parallelograms, on one side each. Original: hUe.
(defn- trapezoid-points [{:keys [x y width height] :as r} angle]
  (let [c (slant r angle) right (+ x width) bottom (+ y height)]
    (if (pos? c)
      [[(+ x c) y] [(- right c) y] [right bottom] [x bottom]]
      [[x y] [right y] [(+ right c) bottom] [(- x c) bottom]])))

(defmethod shape-path :trapezoid [object]
  (turned-polygon object #(trapezoid-points % 71.565)))

(defmethod shape-path :flipped-trapezoid [object]
  (turned-polygon object #(trapezoid-points % 108.435)))

(defn ellipse-point
  "A point on the side of the ellipse at `c` with radii `rx` `ry`, with its
  handles running clockwise. Original: esb."
  [side [cx cy] rx ry]
  ;; esb's unit circle (Jrb) rounds the constant to six places.
  (let [hx (r5 (* rx 0.552284)) hy (r5 (* ry 0.552284))]
    (case side
      :right [[(+ cx rx) cy] [0 (- hy)] [0 hy]]
      :bottom [[cx (+ cy ry)] [hx 0] [(- hx) 0]]
      :left [[(- cx rx) cy] [0 hy] [0 (- hy)]]
      :top [[cx (- cy ry)] [(- hx) 0] [hx 0]])))

(defn- cylinder-ry
  "The cylinder's cap radius: an eighth of its width, at most a sixth of its
  height, rounded to the grid when larger than it. Original: pUe."
  [{:keys [width height]}]
  (let [v (min (/ width 8) (/ height 6))] (if (< shape-grid v) (round-to-grid v shape-grid) v)))

(defn- brace-size "Original: jUe's b." [{:keys [width height]}] (min 20 (/ height 8) (/ width 4)))

(defmulti content-padding
  "Extra space a shape keeps around its text: {:top :bottom :left :right}.
  Original: the :content-padding render-shape methods pass to ZTe."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod content-padding :default [_] nil)

(defmethod content-padding :cylinder [object]
  (let [g (* 2 (cylinder-ry (get-in (unturned-object object) [:data :rect])))
        k (round-to-grid (/ g 4) shape-grid)]
    (case (mod (angle-of object) 360)
      0 {:top g :bottom k}
      90 {:right g :left k}
      180 {:bottom g :top k}
      270 {:left g :right k})))

(defn- brace-side
  "The side a brace opens towards: its base side (`base` 0 or 180 degrees)
  turned by the shape's angle. Original: iUe."
  [object base]
  (case (mod (+ base (angle-of object)) 360) 0 :right 90 :bottom 180 :left 270 :top))

(defn- brace-padding [object base]
  {(brace-side object base) (* 2 (brace-size (get-in object [:data :rect])))})

(defmethod content-padding :left-brace [object] (brace-padding object 0))
(defmethod content-padding :right-brace [object] (brace-padding object 180))

(defn- ellipse-point-reversed
  "`ellipse-point` with its handles running counterclockwise. Original: Prb
  with :reversed?."
  [side c rx ry]
  (let [[p hin hout] (ellipse-point side c rx ry)] [p hout hin]))

(defn- brace-path
  "Down the right edge from the top corner, in to the point at the middle and
  back out to the bottom corner, in the unturned rect, then turned by the base
  and the shape's angle. Original: jUe."
  [object base]
  (let [{:keys [x y width height]} (get-in (unturned-object object) [:data :rect])
        b (brace-size (get-in object [:data :rect]))
        right (+ x width)
        t (- right b b)
        cy (+ y (/ height 2))
        v [right (+ y b)]
        r' [right (- (+ y height) b)]
        yv [t (- cy b)]
        bv [t (+ cy b)]]
    (turn-path object
               (paper/path [(ellipse-point-reversed :top v b b)
                            (ellipse-point-reversed :left v b b)
                            (ellipse-point :right yv b b)
                            (ellipse-point :bottom yv b b)
                            [t cy]
                            (ellipse-point :top bv b b)
                            (ellipse-point :right bv b b)
                            (ellipse-point-reversed :left r' b b)
                            (ellipse-point-reversed :bottom r' b b)]
                           false)
               (+ base (angle-of object)))))

(defmethod shape-path :left-brace [object] (brace-path object 0))
(defmethod shape-path :right-brace [object] (brace-path object 180))

(defmethod shape-path :cylinder [object]
  ;; The outline: the whole top ellipse, the right side, the bottom's front
  ;; half and the left side, left open. Original: the :cylinder render-shape
  ;; (pUe, mUe, nUe).
  (let [{:keys [x y width height]} (get-in (unturned-object object) [:data :rect])
        rx (/ width 2)
        ry (cylinder-ry {:width width :height height})
        cx (+ x rx)
        top [cx (+ y ry)]
        bottom [cx (- (+ y height) ry)]]
    (turn-path object
               (paper/path [(ellipse-point :right top rx ry)
                            (ellipse-point :bottom top rx ry)
                            (ellipse-point :left top rx ry)
                            (ellipse-point :top top rx ry)
                            (ellipse-point :right top rx ry)
                            (ellipse-point :right bottom rx ry)
                            (ellipse-point :bottom bottom rx ry)
                            (ellipse-point :left bottom rx ry)
                            [x (+ y ry)]]
                           false)
               (angle-of object))))

;; Stars and clouds go round an ellipse through spikes placed at random,
;; kept on the object (:spikes) while its size gives the same number of
;; them (:spikes-size).

(defn- random-spikes
  "`n` spikes: angles a turn apart with a random lean, each with a random
  distance. Original: rUe / kUe (Math.random, angles first)."
  [n]
  (let [step (/ (* 2 js/Math.PI) n)
        angles (mapv #(+ (* % step) (* (js/Math.random) (/ step 3))) (range n))]
    ;; The last angle comes first.
    (mapv (fn [angle] {:angle angle :dist (js/Math.random)})
          (cons (peek angles) (pop angles)))))

(defn- with-spikes
  "`object` with spikes for its size. Original: the :star and :cloud
  render-shape methods."
  [object per]
  (let [{:keys [width height] :as r} (get-in object [:data :rect])
        n (+ 7 (js/Math.floor (/ (max width height) per)))]
    (if (= n (get-in object [:data :spikes-size]))
      object
      (update object :data assoc :spikes-size n :spikes (random-spikes n)))))

(defn- ellipse-at [{:keys [x y width height]}]
  (let [cx (+ x (/ width 2)) cy (+ y (/ height 2)) rx (/ width 2) ry (/ height 2)]
    (fn [t] [(+ (* rx (js/Math.cos t)) cx) (+ (* ry (js/Math.sin t)) cy)])))

(defn- bulge
  "The point a spike's side bulges out to between `v` and `b`: off the
  middle of the chord, square to it, `k` of half its length. Original: the
  inner step of sUe / lUe (Pq, wrb -90)."
  [[vx vy] [bx by] k]
  (let [hx (* (- bx vx) 0.5) hy (* (- by vy) 0.5)
        ;; Turned -90°: (x, y) -> (y, -x).
        nx (* hy k) ny (* (- hx) k)]
    [(+ (+ vx hx) nx) (+ (+ vy hy) ny)]))

(defn- r5p [[x y]] [(r5 x) (r5 y)])

(defn- cubic-extent
  "Min and max of a cubic's coordinate (p0 p1 p2 p3 along one axis)."
  [p0 p1 p2 p3]
  (let [a (+ p3 (* -3 p2) (* 3 p1) (- p0))
        b (* 2 (+ p2 (* -2 p1) p0))
        c (- p1 p0)
        ;; Derivative / 3: a t^2 + b t + c (in the usual a,b,c of 3(...)).
        a' (* 3 a) b' (* 3 b) c' (* 3 c)
        ts (if (< (js/Math.abs a') 1e-12)
             (if (< (js/Math.abs b') 1e-12) [] [(/ (- c') b')])
             (let [d (- (* b' b') (* 4 a' c'))]
               (if (neg? d) [] (let [sq (js/Math.sqrt d)] [(/ (+ (- b') sq) (* 2 a')) (/ (- (- b') sq) (* 2 a'))]))))
        at (fn [t] (let [u (- 1 t)] (+ (* u u u p0) (* 3 u u t p1) (* 3 u t t p2) (* t t t p3))))
        vs (concat [p0 p3] (map at (filter #(< 0 % 1) ts)))]
    [(apply min vs) (apply max vs)]))

(defn- segments-bounds
  "Bounds of a closed run of [point handle-in handle-out] segments."
  [segs]
  (let [n (count segs)
        curves (for [i (range n)
                     :let [[[x0 y0] _ [ox oy]] (nth segs i)
                           [[x1 y1] [ix iy] _] (nth segs (mod (inc i) n))]]
                 [[x0 (+ x0 ox) (+ x1 ix) x1] [y0 (+ y0 oy) (+ y1 iy) y1]])
        xs (mapcat #(apply cubic-extent (first %)) curves)
        ys (mapcat #(apply cubic-extent (second %)) curves)
        x (apply min xs) y (apply min ys)]
    {:x x :y y :width (- (apply max xs) x) :height (- (apply max ys) y)}))

(defn- fit-segments
  "`segs` scaled and moved to fill `rect`. Original: setBounds of the
  path library (Xqb)."
  [segs rect]
  (let [b (segments-bounds segs)
        sx (if (zero? (:width b)) 1 (/ (:width rect) (:width b)))
        sy (if (zero? (:height b)) 1 (/ (:height rect) (:height b)))
        tx (- (:x rect) (* (:x b) sx))
        ty (- (:y rect) (* (:y b) sy))]
    (mapv (fn [[[x y] [ix iy] [ox oy]]]
            [[(+ (* sx x) tx) (+ (* sy y) ty)] [(* sx ix) (* sy iy)] [(* sx ox) (* sy oy)]])
          segs)))

(defn- stored-segment
  "A segment as the path keeps it: rounded, a bare point without handles."
  [[p [ix iy :as hin] [ox oy :as hout]]]
  (if (and (zero? ix) (zero? iy) (zero? ox) (zero? oy))
    (r5p p)
    [(r5p p) (r5p hin) (r5p hout)]))

(defmethod shape-path :star [object]
  ;; Original: sUe.
  (let [r (get-in object [:data :rect])
        on-ellipse (ellipse-at r)
        k (if (small? r) [1.5 0.5] [0.9 0.3])
        spikes (get-in object [:data :spikes])
        q (on-ellipse (:angle (first spikes)))
        points (second (reduce (fn [[v out] {:keys [angle dist]}]
                                 (let [b (on-ellipse angle)]
                                   [b (conj out (bulge v b (+ (first k) (* (second k) dist))) b)]))
                               [q [q]]
                               (concat (rest spikes) [(first spikes)])))]
    (paper/path (mapv stored-segment (fit-segments (mapv (fn [p] [p [0 0] [0 0]]) points) r)) true)))

(defn- arc-segments
  "The arc from `a` through `b` to `c` as segments of at most 90°.
  Original: dqb with the path library's arc (lpb)."
  [[ax ay :as a] [bx by] [cx cy :as c]]
  (let [d (* 2 (+ (* ax (- by cy)) (* bx (- cy ay)) (* cx (- ay by))))]
    (if (<= (js/Math.abs d) 1e-12)
      [[a [0 0] [0 0]] [c [0 0] [0 0]]]
      (let [q (+ (* ax ax) (* ay ay)) r (+ (* bx bx) (* by by)) t (+ (* cx cx) (* cy cy))
            ox (/ (+ (* q (- by cy)) (* r (- cy ay)) (* t (- ay by))) d)
            oy (/ (+ (* q (- cx bx)) (* r (- ax cx)) (* t (- bx ax))) d)
            radius (js/Math.hypot (- ax ox) (- ay oy))
            ang (fn [x y] (js/Math.atan2 (- y oy) (- x ox)))
            a0 (ang ax ay) a1 (ang bx by) a2 (ang cx cy)
            tau (* 2 js/Math.PI)
            ccw? (> (mod (- a1 a0) tau) (mod (- a2 a0) tau))
            sweep (let [q (- a2 a0)
                        q (if (and (not ccw?) (neg? q)) (mod q tau) q)
                        q (if (and ccw? (pos? q)) (- (mod (- q) tau)) q)]
                    (if (>= (js/Math.abs (- a2 a0)) tau) (if ccw? (- tau) tau) q))
            n (js/Math.ceil (/ (js/Math.abs sweep) (/ js/Math.PI 2)))
            step (/ sweep n)]
        (vec (for [v (range (inc n))
                   :let [y (+ a0 (* step v))
                         rr (* (- radius) (js/Math.sin y))
                         tt (* radius (js/Math.cos y))
                         bb (* (/ 4 3) (js/Math.tan (/ step 4)))]]
               [[(+ ox (* radius (js/Math.cos y))) (+ oy (* radius (js/Math.sin y)))]
                (if (zero? v) [0 0] [(* (- rr) bb) (* (- tt) bb)])
                (if (= v n) [0 0] [(* rr bb) (* tt bb)])]))))))

(defmethod shape-path :cloud [object]
  ;; Original: lUe.
  (let [r (get-in object [:data :rect])
        on-ellipse (ellipse-at r)
        k (if (small? r) [0.5 0.5] [0.4 0.2])
        spikes (get-in object [:data :spikes])
        m (on-ellipse (:angle (first spikes)))
        segs (second (reduce (fn [[v out] {:keys [angle dist]}]
                               (let [b (on-ellipse angle)
                                     arc (arc-segments v (bulge v b (+ (first k) (* (second k) dist))) b)]
                                 [b (-> (pop out)
                                        (conj (assoc (peek out) 2 (nth (first arc) 2)))
                                        (into (rest arc)))]))
                             [m [[m [0 0] [0 0]]]]
                             (concat (rest spikes) [(first spikes)])))]
    (paper/path (mapv stored-segment (fit-segments segs r)) true)))

(defmulti outline-path
  "The closed outline a shape is hit-tested by, when it isn't its path.
  Original: the render-shape methods' :outline-path."
  (fn [object] (get-in object [:data :shape-type])))
(defmethod outline-path :default [_] nil)

(defmethod outline-path :cylinder [object]
  ;; The whole body: the top cap's back half and the bottom cap's front half.
  (let [{:keys [x y width height]} (get-in (unturned-object object) [:data :rect])
        rx (/ width 2)
        ry (cylinder-ry {:width width :height height})
        cx (+ x rx)
        top [cx (+ y ry)]
        bottom [cx (- (+ y height) ry)]]
    (turn-path object
               (paper/path [(ellipse-point :left top rx ry)
                            (ellipse-point :top top rx ry)
                            (ellipse-point :right top rx ry)
                            (ellipse-point :right bottom rx ry)
                            (ellipse-point :bottom bottom rx ry)
                            (ellipse-point :left bottom rx ry)
                            [x (+ y ry)]]
                           true)
               (angle-of object))))

(def text-font-sizes
  "A text object's font size in px by its :font-size. Original: oxb."
  {:xs 13 :s 15 :m 18 :l0 21 :l1 27 :l2 36 :l3 60 :l4 90 :l5 126 :l6 220 :l7 385 :l8 675})

(defn- shape-font-size
  "The px size of the text of a shape: the size its style says. Original: its font size (oJ)."
  [object]
  (get text-font-sizes (get-in object [:data :style :font-size] :m) 18))
(def ^:private shape-padding 8)
(def ^:private shape-icon-min "The smallest icon of a shape (the medium text size's). Original: zTe." 16)

(defn- brace-outline
  "The bracket's hit area: its band along the side it opens to, joined to the
  text rect stretched to it. Original: jUe's :outline-path (a paper.js union
  of the two, which also rounds the band's outer corners; this joins them
  with straight corners)."
  [object base]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        ;; The text rect rounded outwards to whole units (Sq).
        {tx :x ty :y tw :width th :height} (let [{:keys [x y width height]} (get-in object [:data :text-rect])]
                                             {:x (js/Math.floor x) :y (js/Math.floor y)
                                              :width (js/Math.ceil width) :height (js/Math.ceil height)})
        b2 (* 2 (brace-size (get-in object [:data :rect])))
        tr (+ tx tw) tb (+ ty th)
        r (+ x width) bt (+ y height)]
    (paper/path
     (case (brace-side object base)
       :right (let [bx (- r b2)] [[bx y] [r y] [r bt] [bx bt] [bx tb] [tx tb] [tx ty] [bx ty]])
       :left (let [bx (+ x b2)] [[x y] [bx y] [bx ty] [tr ty] [tr tb] [bx tb] [bx bt] [x bt]])
       :top (let [by (+ y b2)] [[x y] [r y] [r by] [tr by] [tr tb] [tx tb] [tx by] [x by]])
       :bottom (let [by (- bt b2)] [[tx ty] [tr ty] [tr by] [r by] [r bt] [x bt] [x by] [tx by]]))
     true)))

(defmethod outline-path :left-brace [object] (brace-outline object 0))
(defmethod outline-path :right-brace [object] (brace-outline object 180))

(defmulti shape-text-box
  "The x and width text gets inside a shape."
  (fn [object] (get-in object [:data :shape-type])))

(defmethod shape-text-box :default [object]
  (let [{:keys [x width]} (get-in object [:data :rect])
        {:keys [left right] :or {left 0 right 0}} (content-padding object)]
    ;; A shape too narrow for its padding has no room for text, at its center.
    (let [w (- width (* 2 shape-padding) left right)]
      (if (neg? w)
        {:x (+ x (/ width 2)) :width 0}
        {:x (+ x shape-padding left) :width w}))))

(defmethod shape-text-box :diamond [object]
  (let [{:keys [x width]} (get-in object [:data :rect])
        inset (js/Math.round (/ width 4))]
    {:x (+ x inset) :width (- width (* 2 inset))}))

(defn- text-inset-vertical
  "How far a shape keeps its text from its top and bottom edges: 4, a diamond
  a quarter of its height. Original: the text padding mL (:uT, the shape
  object type), 4 either side but for the diamond's round(height / 4), which
  ZTe/YTe place the text by."
  [object]
  (if (= :diamond (get-in object [:data :shape-type]))
    (js/Math.round (/ (get-in object [:data :rect :height]) 4))
    4))

(defn- parallelogram-text-box [object angle]
  (let [{:keys [x width] :as r} (get-in object [:data :rect])
        c (js/Math.abs (slant r angle))]
    {:x (+ x c) :width (- width (* 2 c))}))

(defmethod shape-text-box :parallelogram [object] (parallelogram-text-box object 71.565))
(defmethod shape-text-box :flipped-parallelogram [object] (parallelogram-text-box object 108.435))

(defn- shape-text-top
  "Where text `text-h` tall starts in a shape, by its vertical alignment,
  inside the shape's text inset and its content padding."
  [object text-h]
  (let [{:keys [y height]} (get-in object [:data :rect])
        {:keys [top bottom] :or {top 0 bottom 0}} (content-padding object)
        inset (text-inset-vertical object)]
    (case (get-in object [:data :style :vertical-align])
      :top (+ y inset top)
      :bottom (- (+ y height) text-h inset bottom)
      (- (+ y (/ (+ height top (- bottom)) 2)) (/ text-h 2)))))

(declare render-shape)

(declare grown-to-text)

(defmethod render-object :shape [object ctx]
  (render-shape (case (get-in object [:data :shape-type])
                  :star (with-spikes object (if (small? (get-in object [:data :rect])) 50 30))
                  :cloud (with-spikes object 50)
                  (grown-to-text object))
                ctx))

(defn- render-shape [object {:keys [theme]}]
  ;; Only braces and cylinders have an :outline-path; the rest are hit by their path.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :white)
        [fill-tok fill] (color-of theme :fill-outline color)
        [stroke-tok stroke] (color-of theme :stroke-outline color)
        text-col (text-colors theme color (color-of theme :text color)
                              :monochrome? (and (= :fill (get-in object [:data :style :deco])) (not (#{:white :light-gray} color))))
        box (shape-text-box object)
        laid-out (lay-out object (shape-font-size object) (:width box))
        lines (mapcat :lines laid-out)
        lh (layout/line-height (shape-font-size object))
        text-h (layout/lines-height lines)
        cx (+ x (/ width 2))
        icon-name (get-in object [:data :icon-name])
        icon-only? (and icon-name (not (has-text? object)))
        ;; A shape's icon sits over its text, the two as one block; with no text it is
        ;; in the box. Original: YTe, ATe, xTe, zTe and WTe.
        icon-size (when icon-name
                    (let [inset (text-inset-vertical object)
                          {:keys [top bottom] :or {top 0 bottom 0}} (content-padding object)
                          avail (- height (* 2 inset) top bottom)
                          room (if icon-only? (- avail 2) (- avail text-h 4 1))]
                      (max (min room (max (js/Math.floor (/ (min width height) 3)) shape-icon-min)) shape-icon-min)))
        icon-block (when (and icon-name (not icon-only?)) (+ icon-size 1 4))
        block-top (shape-text-top object (+ text-h (or icon-block 0)))
        top (+ block-top (or icon-block 0))
        path (shape-path object)
        d (path-d path)
        widest (reduce max 0 (map :width lines))
        ;; Braces have no fill (jUe's :no-fill?) and keep their center.
        brace? (#{:left-brace :right-brace} (get-in object [:data :shape-type]))
        ;; Text centers in its box (off the rect's center when padded).
        text-cx (+ (:x box) (/ (:width box) 2))
        align (get-in object [:data :style :text-align] :center)
        line-x (fn [center]
                 (fn [{:keys [width]}]
                   (case align
                     :left (:x box)
                     :right (- (+ (:x box) (:width box)) width)
                     (- center (/ width 2)))))
        content-x (case align
                    :left (:x box)
                    :right (- (+ (:x box) (:width box)) (js/Math.ceil widest))
                    (- text-cx (/ (js/Math.ceil widest) 2)))
        icon-rect (when icon-name
                    (let [[ax aw] (if icon-only? [(:x box) (:width box)] [content-x (js/Math.ceil widest)])
                          ix (case align :left ax :right (- (+ ax aw) icon-size) (- (+ ax (/ aw 2)) (/ icon-size 2)))
                          inset (text-inset-vertical object)
                          {ptop :top pbottom :bottom :or {ptop 0 pbottom 0}} (content-padding object)
                          iy (if icon-only?
                               (case (get-in object [:data :style :vertical-align])
                                 :top (+ y inset ptop)
                                 :bottom (- (+ y height) inset pbottom icon-size)
                                 (- (+ y (/ (+ height ptop (- pbottom)) 2)) (/ icon-size 2)))
                               (+ block-top 1))]
                      {:x ix :y iy :width icon-size :height icon-size}))
        icon-match (when icon-name (match-icon icon-name icon-size (get-in object [:data :style :icon-deco] :fill)))
        icon-el (when icon-match
                  (icon-gfx icon-match {:x (:x icon-rect) :y (:y icon-rect) :size icon-size :id (:item-id object)
                                        :color (color-of theme :text color)}))]
    (-> object
        (cond-> icon-rect (assoc-in [:data :icon-rect] icon-rect)
                (not icon-rect) (update :data dissoc :icon-rect))
        (cond-> brace? (assoc-in [:data :center] {:x cx :y (+ y (/ height 2))}))
        (assoc-in [:data :text-rect] (assoc box :y top :height text-h))
        (as-> o (if-let [outline (outline-path o)]
                  (assoc-in o [:data :outline-path] outline)
                  (update o :data dissoc :outline-path)))
        (assoc-in [:data :path] path)
        (assoc-in [:data :text-rect] (assoc box :y top :height text-h))
        (as-> o (if (has-text? o)
                  (assoc-in o [:data :text-content-rect] {:x content-x :y top
                                                          :width (js/Math.ceil widest) :height text-h})
                  (update o :data dissoc :text-content-rect)))
        (assoc-in [:data :gfx]
                  (let [deco (get-in object [:data :style :deco])
                        text (text-gfx laid-out top (shape-font-size object) (line-x text-cx) text-col)]
                    (cond
                      brace?
                      (let [[tok col] (color-of theme :bg color)]
                        [:g
                         [:path {:d d :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width 2
                                 :data-stroke tok :stroke col}]
                         text
                         icon-el])

                      ;; Filled: the color itself, with no outline. Original: the :fill deco of a shape.
                      (= :fill deco)
                      (let [[bg-tok bg] (color-of theme :bg color)]
                        [:g [:path {:d d :data-fill bg-tok :fill bg}] text icon-el])

                      ;; Outlined or dashed with no fill: only the line, in the color of its token.
                      (get-in object [:data :style :no-fill?])
                      (let [[tok col] (color-of theme :stroke-outline-no-fill color)]
                        [:g
                         [:path (cond-> {:d d :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width 2
                                         :data-stroke tok :stroke col}
                                  (= :dashes deco) (assoc :stroke-dasharray "5, 8" :stroke-dashoffset 7))]
                         text
                         icon-el])

                      :else
                      [:g
                       [:path {:d d :data-fill fill-tok :fill fill}]
                       [:path (cond-> {:d d :fill :none :stroke-linecap :round :stroke-linejoin :round :stroke-width 2
                                       :data-stroke stroke-tok :stroke stroke}
                                (= :dashes deco) (assoc :stroke-dasharray "5, 8" :stroke-dashoffset 7))]
                       text
                       icon-el]))))))

(defn shape-content-min
  "The smallest {:width :height} a shape's text fits in when the shape is
  resized to its rect: the text laid out as at that rect (as wide as its
  widest line, as tall as its lines) plus what the shape keeps around its
  text (the padding of its text box, its text inset, content padding); nil
  without text. Original: cUe over the text engine's ZTe/YTe, which
  `m7b` takes as the :content-min-fn of a shape resized from the left or top."
  [object]
  (when (has-text? object)
    (let [r (get-in object [:data :rect])
          laid-out (lay-out object (shape-font-size object) (:width (shape-text-box object)))
          lines (mapcat :lines laid-out)
          widest (js/Math.ceil (reduce max 0 (map :width lines)))
          text-h (layout/lines-height lines)
          {:keys [top bottom] :or {top 0 bottom 0}} (content-padding object)
          with-rect (fn [k v] (assoc-in object [:data :rect k] v))
          ;; (The text box and the inset grow with the shape: the smallest
          ;; shape whose box holds the text.)
          width (some #(when (>= (:width (shape-text-box (with-rect :width %))) widest) %)
                      (range widest (+ (* 4 widest) 400)))
          height (some #(when (>= (- % (* 2 (text-inset-vertical (with-rect :height %))) top bottom) text-h) %)
                       (range (js/Math.ceil text-h) (+ (* 4 text-h) 400)))]
      {:width (or width (:width r)) :height (or height (:height r))})))

(defn- grown-to-text
  "`object` as big as its text needs it: its text laid out in its text box, a shape that is too small
  for the lines (or a word) grows by what they take more than the box has, once (a diamond's box
  grows with it, so the next render grows it again). Original: the shape's text engine (YTe,
  TTe), which gives the object the room the text took."
  [object]
  (if-not (has-text? object)
    object
    (let [ideal (get-in object [:data :ideal-size])
          ;; The size it was drawn or resized to is what the text grows it from, so
          ;; that it is that size again when the text is less. Original: YTe's
          ;; (merge rect ideal-size).
          {:keys [width height] :as r} (cond-> (get-in object [:data :rect])
                                         (and (number? (:width ideal)) (number? (:height ideal)))
                                         (merge (select-keys ideal [:width :height])))
          object (assoc-in object [:data :rect] r)
          box (shape-text-box object)
          lines (mapcat :lines (lay-out object (shape-font-size object) (:width box)))
          widest (js/Math.ceil (reduce max 0 (map :width lines)))
          {:keys [top bottom] :or {top 0 bottom 0}} (content-padding object)
          room-h (- height (* 2 (text-inset-vertical object)) top bottom)
          text-h (layout/lines-height lines)
          more-w (max 0 (- widest (:width box)))
          more-h (max 0 (- text-h room-h))
          ;; A diamond's text box and inset grow with it (a quarter of its size): it grows
          ;; to the smallest size whose box holds the text, as the original's does (a
          ;; diamond of 192 grows to 240 for five lines, 120 high).
          diamond? (= :diamond (get-in object [:data :shape-type]))
          fit (fn [from fits?] (or (some #(when (fits? %) %) (range from (+ (* 3 from) 400))) from))
          w' (if (and diamond? (pos? more-w))
               (fit (+ width more-w) #(>= (- % (* 2 (js/Math.round (/ % 4)))) widest))
               (+ width more-w))
          h' (if (and diamond? (pos? more-h))
               (fit (+ height more-h) #(>= (- % (* 2 (js/Math.round (/ % 4))) top bottom) text-h))
               (+ height more-h))]
      (if (and (zero? more-w) (zero? more-h))
        object
        (assoc-in object [:data :rect] (assoc r :width w' :height h'))))))

;; ---------------------------------------------------------------------------
;; Dividers (lines)

(defmethod render-object :w-divider [object {:keys [theme]}]
  ;; A 2px line between two corners of the rect. Original: the :w-divider
  ;; renderer of the wireframe components. Its selection (the endpoint
  ;; handles) is board.selection.views, board.wireframe.divider.endpoint.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {frx :rx fry :ry} (get-in object [:data :from-rel] {:rx 0 :ry 0})
        {trx :rx tRy :ry} (get-in object [:data :to-rel] {:rx 1 :ry 1})
        [x1 y1] [(+ x (* frx width)) (+ y (* fry height))]
        [x2 y2] [(+ x (* trx width)) (+ y (* tRy height))]
        [tok col] (color-of theme :stroke-outline-no-fill (get-in object [:data :style :color] :silver))]
    (update object :data assoc
            :path (paper/path [[x1 y1] [x2 y2]] false)
            :gfx [:g [:line (cond-> {:x1 x1 :y1 y1 :x2 x2 :y2 y2 :stroke-width 2 :data-stroke tok :stroke col}
                              (= :dashes (get-in object [:data :style :deco]))
                              (assoc :stroke-dasharray "8, 8" :stroke-dashoffset 0))]])))

;; A cross: both diagonals of the rect, 2px with round caps. Original: the
;; :w-cross renderer (main.js:505863).
(defmethod render-object :w-cross [object {:keys [theme]}]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        [_ col] (color-of theme :stroke-outline-no-fill (get-in object [:data :style :color] :silver))
        a (paper/path [[x y] [(+ x width) (+ y height)]] false)
        b (paper/path [[(+ x width) y] [x (+ y height)]] false)
        path (paper/compound [a b])]
    (update object :data assoc
            :path path
            :gfx [:g [:path {:d (paper/path-data path 3) :fill "none" :stroke col :stroke-width 2 :stroke-linecap "round"}]])))

;; ---------------------------------------------------------------------------
;; Text

(defmethod render-object :text [object {:keys [theme]}]
  ;; An autosized text is as wide as its text; otherwise (once resized) it
  ;; keeps its width and wraps in it. Its lines are aligned within that width.
  (let [{:keys [x y width]} (get-in object [:data :rect])
        fixed? (and (not (get-in object [:data :autosize])) (number? width))
        color (get-in object [:data :style :color] :default)
        font-size (get text-font-sizes (get-in object [:data :style :font-size] :m) 18)
        align (get-in object [:data :style :text-align] :left)
        text-col (text-colors theme color (color-of theme :text-col color))
        laid-out (lay-out object font-size (when fixed? width))
        lines (mapcat :lines laid-out)
        ;; The text is as wide as its widest line with its list indent. An
        ;; autosized text that grows or shrinks keeps its centre (centered) or
        ;; its right edge (right aligned) where they were.
        new-width (if fixed? width (layout/text-width (map #(update % :width + (:indent % 0)) lines)))
        old-width (when-not fixed? (get-in object [:data :rect :width]))
        x (if (and (number? old-width) (pos? old-width))
            (case align
              :center (+ x (/ (- old-width new-width) 2))
              :right (+ x (- old-width new-width))
              x)
            x)
        new-height (layout/lines-height lines)
        old-height (get-in object [:data :rect :height])
        ;; A text that grows or shrinks keeps its middle (centered) or its bottom (bottom aligned) where it was.
        y (if (number? old-height)
            (case (get-in object [:data :style :vertical-align])
              :center (+ y (/ (- old-height new-height) 2))
              :bottom (+ y (- old-height new-height))
              y)
            y)
        r {:x x :y y :width new-width :height new-height}
        line-x (fn [{:keys [width indent] :or {indent 0}}]
                 (+ x (case align
                        :center (/ (- (:width r) width indent) 2)
                        :right (- (:width r) width indent)
                        0)))]
    (-> object
        (assoc-in [:data :rect] r)
        (assoc-in [:data :text-rect] r)
        ;; The boxes of the text's links (a click opens one), collected onto a list, the last first.
        (assoc-in [:data :hitboxes]
                  (some->> (second (reduce (fn [[top out] {:keys [id lines]}]
                                             [(+ top (layout/lines-height lines))
                                              (into out (link-hitboxes lines (+ (line-x (first lines)) (:indent (first lines) 0)) top font-size id))])
                                           [y []] laid-out))
                           seq
                           (into ())))
        (assoc-in [:data :gfx] (text-gfx laid-out y font-size line-x text-col)))))

(defn text-of [object] (str/join "\n" (map (comp layout/block-text val) (blocks object))))

;; ---------------------------------------------------------------------------
;; Sections

;; Device frames: the screen's background (with the screen's corners on an
;; iPhone 14), and over the frame's contents the status bar and keyboard
;; images, the label and the device's border. Original: render-frame ($Zc,
;; nQm), m0c with a_c, and render-frame-border (b_c).

(defn- fill-attrs [theme tok color] (let [[t c] (color-of theme tok color)] {:data-fill t :fill c}))
(defn- stroke-attrs [theme tok color] (let [[t c] (color-of theme tok color)] {:data-stroke t :stroke c}))

(defn- frame-image
  "One status bar or keyboard image, when the frame shows it. Original: a_c."
  [object {:keys [key image-paths dark-image-paths image-sizes align]} dark?]
  (let [v (get-in object [:data key])
        k (if (frame/landscape? object) [:landscape v] v)
        path (or (when dark? (get dark-image-paths k)) (get image-paths k))]
    (when-let [href (some-> path frame/resource-url)]
      (let [b (frame/content-rect object)
            {:keys [width height]} (get image-sizes k)]
        [:image {:x (:x b) :y (if (= :bottom align) (- (+ (:y b) (:height b)) height) (:y b))
                 :width width :height height :xlink-href href}]))))

(defn- device-transform
  "Turned a quarter turn for landscape."
  [object {:keys [x y height]}]
  (if (frame/landscape? object)
    (str "translate(" x " " (+ y height) ") rotate(-90)")
    (str "translate(" x " " y ")")))

(defn- device-dims
  "[width height] of the device upright."
  [object {:keys [width height]}]
  (if (frame/landscape? object) [height width] [width height]))

(defmulti frame-border
  "The device drawn around a frame. Original: render-frame-border (b_c)."
  (fn [object _theme _color] (frame/frame-type object)))
(defmethod frame-border :default [_ _ _] nil)

(defmethod frame-border :desktop [object theme color]
  (let [{:keys [x y width] :as r} (get-in object [:data :rect])
        c width]
    [:g {:transform (str "translate(" x " " y ")")}
     [:path (merge {:d (str "M0 4C0 2 2 0 4 0H" (- c 4) "C" (- c 2) " 0 " c " 2 " c " 4V36H0V4Z")}
                   (fill-attrs theme :frame-device color))]
     [:g (fill-attrs theme :frame-detail color)
      [:circle {:cx 18 :cy 18 :r 6}]
      [:circle {:cx 34 :cy 18 :r 6}]
      [:circle {:cx 50 :cy 18 :r 6}]]]))

(defmethod frame-border :iphone-14 [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)
        k (get-in frame/screen-insets [:iphone-14 :top])
        m (- (frame/corner-radii :iphone-14) (/ k 2))]
    [:g {:transform (device-transform object r)}
     [:rect (merge {:x (/ k 2) :y (/ k 2) :width (- d k) :height (- g k) :fill :none :stroke-width k :rx m :ry m}
                   (stroke-attrs theme :frame-device color))]
     [:rect (merge {:x 158 :y 37 :width 124 :height 36 :rx 18} (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx 264 :cy 55 :r 14} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x 162 :y 41 :width 84 :height 28 :rx 14} (fill-attrs theme :frame-detail color))]]))

(defmethod frame-border :iphone-x [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M64 0C29 0 0 29 0 64V" (- g 64) "C0 " (- g 29) " 29 " g " 64 " g "H" (- d 64) "C" (- d 29) " " g
                            " " d " " (- g 29) " " d " " (- g 64) "V64C" d " 29 " (- d 29) " 0 " (- d 64) " 0H64ZM" (- d 130)
                            " 54H" (- d 294) "C" (- d 307) " 54 " (- d 318) " 43 " (- d 318) " 28C" (- d 318) " 26 " (- d 320)
                            " 24 " (- d 323) " 24H62C41 24 24 41 24 62V" (- g 62) "C24 " (- g 41) " 41 " (- g 24) " 62 "
                            (- g 24) "H" (- d 62) "C" (- d 41) " " (- g 24) " " (- d 24) " " (- g 41) " " (- d 24) " "
                            (- g 62) "V62C" (- d 24) " 41 " (- d 41) " 24 " (- d 62) " 24L" (- d 102) " 24C" (- d 105) " 24 "
                            (- d 107) " 26 " (- d 107) " 29C" (- d 107) " 43 " (- d 118) " 54 " (- d 131) " 54Z")}
                   (fill-attrs theme :frame-device color))]
     [:path (merge {:transform (str "translate(" (- d 239) " 27)")
                    :d "M76 4C76 7 74 9 71 9C69 9 67 7 67 4C67 2 69 0 71 0C74 0 76 2 76 4ZM3 1C2 1 0 3 0 4C0 6 2 8 3 8H49C51 8 53 6 53 4C53 3 51 1 49 1H3Z"}
                   (fill-attrs theme :frame-detail color))]]))

(defmethod frame-border :iphone-8 [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M" (- d 76) " " g "C" (- d 7) " " g " " d " " (- g 59) " " d " " (- g 75) "V74C" d " 15 "
                            (- d 40) " 0 " (- d 74) " 0H75C23 0 0 31 0 74V" (- g 75) "C0 " (- g 49) " 7 " g " 75 " g "H"
                            (- d 76) "ZM" (- d 24) " 108H24V" (- g 112) "H" (- d 24) "V108Z")}
                   (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx (- d 280) :cy 57 :r 7} (fill-attrs theme :frame-detail color))]
     [:circle (merge {:cx (- d 212) :cy 29 :r 5} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x (- d 250) :y 54 :width 76 :height 6 :rx 3 :ry 3} (fill-attrs theme :frame-detail color))]
     [:circle (merge {:cx (- d 212) :cy (- g 63) :r 32 :fill :none :stroke-width 4} (stroke-attrs theme :frame-detail color))]]))

(defmethod frame-border :ipad [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M50 0C22 0 0 22 0 50V" (- g 50) "C0 " (- g 22) " 22 " g " 50 " g "H" (- d 50) "C" (- d 22) " " g
                            " " d " " (- g 22) " " d " " (- g 50) "V50C" d " 22 " (- d 22) " 0 " (- d 50) " 0H50ZM" (- d 56)
                            " 112H56V" (- g 112) "H" (- d 56) "V112Z")}
                   (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx (- d 440) :cy 58 :r 7} (fill-attrs theme :frame-detail color))]
     [:circle (merge {:cx (- d 440) :cy (- g 53) :r 26 :fill :none :stroke-width 4} (stroke-attrs theme :frame-detail color))]]))

(defmethod frame-border :android [object theme color]
  (let [r (get-in object [:data :rect])
        [d g] (device-dims object r)]
    [:g {:transform (device-transform object r)}
     [:path (merge {:fill-rule :evenodd :clip-rule :evenodd
                    :d (str "M5 23C0 33 0 45 0 69V" (- g 69) "C0 " (- g 45) " 0 " (- g 33) " 5 " (- g 23) "C9 " (- g 15) " 15 "
                            (- g 9) " 23 " (- g 5) "C33 " g " 45 " g " 69 " g "H" (- d 69) "C" (- d 45) " " g " " (- d 33) " "
                            g " " (- d 23) " " (- g 5) "C" (- d 15) " " (- g 9) " " (- d 9) " " (- g 15) " " (- d 5) " "
                            (- g 23) "C" d " " (- g 33) " " d " " (- g 45) " " d " " (- g 69) "V69C" d " 45 " d " 33 " (- d 5)
                            " 23C" (- d 9) " 15 " (- d 15) " 9 " (- d 23) " 5C" (- d 33) " 0 " (- d 45) " 0 " (- d 69)
                            " 0H69C45 0 33 0 23 5C15 9 9 15 5 23ZM41 60C29 60 20 69 20 81V" (- g 73) "C20 " (- g 61) " 29 "
                            (- g 52) " 41 " (- g 52) "H" (- d 41) "C" (- d 29) " " (- g 52) " " (- d 20) " " (- g 61) " "
                            (- d 20) " " (- g 73) "V81C" (- d 20) " 69 " (- d 29) " 60 " (- d 41) " 60H41Z")}
                   (fill-attrs theme :frame-device color))]
     [:circle (merge {:cx (- d 342) :cy 37 :r 7} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x (- d 274) :y 20 :width 148 :height 8 :rx 4 :ry 4} (fill-attrs theme :frame-detail color))]
     [:rect (merge {:x (- d 274) :y (- g 24) :width 148 :height 8 :rx 4 :ry 4} (fill-attrs theme :frame-detail color))]]))

(def ^:private watch-axes
  "The coordinates each path command takes. Original: pZc (whose :h is
  measured vertically)."
  {:c [:x :y :x :y :x :y] :m [:x :y] :l [:x :y] :v [:y] :h [:y] :z []})

(defn- stretched-path
  "Path `commands` drawn for a device of `base` size stretched to `rect`:
  coordinates in the first half keep their distance from the start, the rest
  from the end. Original: rZc with qZc."
  [base rect commands]
  (apply str
         (for [[cmd & nums] commands]
           (str (str/upper-case (name cmd))
                (str/join " " (map (fn [k axis]
                                     (let [dim (if (= :x axis) :width :height)
                                           m (get base dim) q (get rect dim)
                                           v (if (< k (/ m 2)) k (- q (- m k)))]
                                       (/ (js/Math.round (* v 100)) 100)))
                                   nums (watch-axes cmd)))))))

(def ^:private watch-outline
  [[:m 63.0211 6.49537] [:c 66.0141 5.18041 76.9991 0.354153 121.528 0] [:l 122.745 0.00729162]
   [:c 164.26 0.329351 175.781 5.672 177.875 6.78439] [:l 178.05 6.87729] [:c 183.702 9.87805 185.956 11.0747 187.419 20.411]
   [:c 187.72 22.3344 188.02 24.8034 188.365 27.649] [:l 188.365 27.6501] [:v 27.6503]
   [:c 189.713 38.7592 191.758 55.6066 197.321 68.1344] [:c 199.583 73.2289 203.48 77.7459 207.867 81.931]
   [:c 208.731 82.7551 209.583 83.4763 210.411 84.1255] [:c 220.218 89.9542 228.202 98.4538 233.406 108.666]
   [:c 240 121.608 240 138.55 240 172.433] [:v 258.833] [:c 240 292.716 240 309.658 233.406 322.599]
   [:c 228.059 333.093 219.776 341.778 209.596 347.616] [:c 209.028 348.088 208.451 348.597 207.867 349.153]
   [:c 203.48 353.339 199.583 357.855 197.321 362.95] [:c 191.86 375.247 189.945 391.116 188.542 402.741]
   [:l 188.542 402.742] [:c 188.15 405.994 187.797 408.914 187.419 411.331] [:c 187.341 411.828 187.27 412.321 187.2 412.81]
   [:c 185.708 423.189 184.511 431.516 122.746 431.995] [:l 121.528 432.002] [:c 55.7615 431.479 54.3237 423.248 52.7761 414.389]
   [:c 52.7164 414.047 52.6566 413.704 52.5928 413.361] [:c 52.156 411.008 51.7277 407.412 51.2188 403.14] [:l 51.2188 403.14]
   [:c 49.7295 390.635 47.5501 372.338 42.4452 362.45] [:c 39.9657 357.648 36.7838 353.092 32.0111 349.153]
   [:c 30.9922 348.313 30.0542 347.569 29.1897 346.901] [:c 19.5651 341.08 11.7269 332.673 6.59411 322.599]
   [:c 0 309.658 0 292.716 0 258.833] [:v 172.433] [:c 0 138.55 0 121.608 6.59411 108.666]
   [:c 11.4987 99.0406 18.8735 90.9367 27.9165 85.1566] [:c 29.1135 84.2515 30.4698 83.2029 32.0111 81.931]
   [:c 36.7838 77.9924 39.9657 73.4368 42.4452 68.6344] [:c 47.4976 58.8485 49.8435 40.5567 51.4028 28.3976] [:v 28.3976]
   [:c 51.9574 24.0738 52.4124 20.5255 52.8544 18.411] [:c 54.5391 10.3502 57.5928 8.88029 63.0176 6.49691]
   [:l 63.0211 6.49537] [:z]
   [:m 28 158.4] [:c 28 139.358 28 129.837 31.7058 122.564] [:c 34.9655 116.167 40.1668 110.965 46.5643 107.706]
   [:c 53.8373 104 63.3582 104 82.4 104] [:h 157.6] [:c 176.642 104 186.163 104 193.436 107.706]
   [:c 199.833 110.965 205.035 116.167 208.294 122.564] [:c 212 129.837 212 139.358 212 158.4] [:v 273.6]
   [:c 212 292.642 212 302.163 208.294 309.436] [:c 205.035 315.833 199.833 321.035 193.436 324.294]
   [:c 186.163 328 176.642 328 157.6 328] [:h 82.4] [:c 63.3582 328 53.8373 328 46.5643 324.294]
   [:c 40.1668 321.035 34.9655 315.833 31.7058 309.436] [:c 28 302.163 28 292.642 28 273.6] [:v 158.4] [:z]])

(def ^:private watch-screen
  [[:m 34.773 91.385] [:c 43.7773 86.5662 54.2019 84 78.8316 84] [:h 161.168] [:c 185.798 84 196.223 86.5662 205.227 91.385]
   [:c 214.231 96.2037 219.804 101.283 224.62 110.293] [:c 229.436 119.303 232 130.233 232 154.879] [:v 277.121]
   [:c 232 298.206 229.933 311.701 225.118 320.711] [:c 220.302 329.721 213.733 336.294 204.729 341.113]
   [:c 195.725 345.932 185.798 348 161.168 348] [:h 78.8316] [:c 54.2019 348 44.275 345.932 35.2708 341.113]
   [:c 26.2665 336.294 19.6977 329.721 14.8822 320.711] [:c 10.0667 311.701 8 298.189 8 277.121] [:v 154.879]
   [:c 8 130.233 10.5645 119.303 15.38 110.293] [:c 20.1955 101.283 25.7688 96.2037 34.773 91.385] [:z]
   [:m 31.7058 122.564] [:c 28 129.837 28 139.358 28 158.4] [:v 273.6] [:c 28 292.642 28 302.163 31.7058 309.436]
   [:c 34.9655 315.833 40.1668 321.035 46.5643 324.294] [:c 53.8373 328 63.3582 328 82.4 328] [:h 157.6]
   [:c 176.642 328 186.163 328 193.436 324.294] [:c 199.833 321.035 205.035 315.833 208.294 309.436]
   [:c 212 302.163 212 292.642 212 273.6] [:v 158.4] [:c 212 139.358 212 129.837 208.294 122.564]
   [:c 205.035 116.167 199.833 110.965 193.436 107.706] [:c 186.163 104 176.642 104 157.6 104] [:h 82.4]
   [:c 63.3582 104 53.8373 104 46.5643 107.706] [:c 40.1668 110.965 34.9655 116.167 31.7058 122.564] [:z]])

(defmethod frame-border :apple-watch [object theme color]
  (let [{:keys [x y] :as r} (get-in object [:data :rect])
        base (frame/frame-sizes :apple-watch)]
    [:g {:transform (str "translate(" x " " y ")")}
     [:path (merge {:d (stretched-path base r watch-outline) :fill-rule :evenodd} (fill-attrs theme :frame-device-alt color))]
     [:path (merge {:d (stretched-path base r watch-screen) :fill-rule :evenodd} (fill-attrs theme :frame-device color))]]))

(defn- frame-bg
  "The screen's background. Original: frame-bg (nQm)."
  [object theme color]
  (merge (frame/content-rect object)
         (when (= :iphone-14 (frame/frame-type object))
           (let [c (frame/iphone-14-screen-radius)] {:rx c :ry c}))
         (fill-attrs theme :frame-bg color)))

(defmethod render-object :frame [object {:keys [theme dark-mode?]}]
  ;; A frame's name is its :text; the canvas draws it as the frame label
  ;; (KXh), so the label element's text stays empty.
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        plain? (contains? #{nil :plain} (frame/frame-type object))
        color (get-in object [:data :style :color] :white)
        [border-tok border] (color-of theme :frame-border color)
        [label-tok label] (color-of theme :bg :silver)
        name (get-in object [:data :text])
        label-w (max 16 (if (seq name) (js/Math.ceil (layout/measure name 13)) 0))
        content [:g.content
                 [:g [:g [:g [:g nil nil
                              [:text {:hover-props {} :data-fill label-tok :fill label}
                               [:tspan {:x x :y (+ y 12.5) :font-family layout/font-family :font-size 13
                                        :font-style :normal :font-weight :normal}
                                ""]]]]]]]
        images (filter :image-paths (get frame/frame-images (frame/frame-type object)))]
    (update object :data merge
            {:gfx (cond
                    ;; Original: the :plain border ($Zc), filled (ix) or outlined.
                    (and plain? (frame/filled? object))
                    [:rect (merge (get-in object [:data :rect]) (fill-attrs theme :frame-bg color))]
                    plain?
                    [:rect.border {:x x :y y :width width :height height :rx 3 :fill :none :stroke-width 2
                                   :data-stroke border-tok :stroke border}]
                    :else [:g [:rect (frame-bg object theme color)]])
             :overlay-gfx (-> (into [:g] (map #(frame-image object % dark-mode?)) images)
                              (conj content (frame-border object theme color)))
             :text-anchor {:x x :y (- y 16)}
             :text-rect {:x x :y (- y 16) :width label-w :height 16}})))

;; ---------------------------------------------------------------------------
;; Mind maps

(defn mindmap-level-style
  "Font size and padding of a mind map node at `level`."
  [level]
  (case level
    0 {:font-size 27 :px 20 :py 18}
    1 {:font-size 21 :px 9 :py 4}
    {:font-size 18 :px 9 :py 0}))

(defmethod render-object :mindmap [object {:keys [theme]}]
  ;; The node's size and text. A child's branch line (the second element of
  ;; its :g.mindmap) and every node's :container-rect come from the map's
  ;; layout (board.mindmap.layout), which runs after a node changes.
  ;; A node's icon (its :icon-name, at the :left or :right of the text) takes room
  ;; in the padding. Original: the :mindmap renderer (Enf with ynf) and its
  ;; padding (mL on :mindmap, Hte, bue).
  (let [{:keys [x y]} (get-in object [:data :rect])
        level (get-in object [:data :level] 0)
        {:keys [font-size px py]} (mindmap-level-style level)
        lh (layout/line-height font-size)
        laid-out (lay-out object font-size nil)
        lines (mapcat :lines laid-out)
        tw (layout/text-width lines)
        th (max lh (layout/lines-height lines))
        url (let [u (get-in object [:data :url])] (when (and (string? u) (not (str/blank? u))) u))
        ;; A link adds its 20px button (and 5 of room after any text) to the
        ;; right padding. Original: mL on :mindmap.
        icon-name (get-in object [:data :icon-name])
        icon-size (if (zero? level) 24 16)
        icon-place (get-in object [:data :icon-placement] :left)
        icon-match (when icon-name (match-icon icon-name icon-size (get-in object [:data :style :icon-deco] :fill)))
        icon-room (if icon-name (+ icon-size (if (pos? tw) (if (zero? level) 14 7) 0)) 0)
        link-room (if url (+ 20 (if (or (pos? tw) icon-name) 5 0)) 0)
        pad-left (+ px (if (= :left icon-place) icon-room 0))
        pad-right (+ px (if (= :right icon-place) icon-room 0) link-room)
        w (+ tw pad-left pad-right)
        h (+ th (* 2 py))
        r {:x x :y y :width w :height h}
        [bg-tok bg] (color-of theme :bg :white)
        text-col (text-colors theme :white (color-of theme :text :white))
        local {:x pad-left :y py :width tw :height th}
        ;; A vertical map centres its nodes' text.
        vertical? (= :vertical (or (get-in object [:data :style :layout]) (get-in object [:data :inherited-style :layout])))
        content-gfx (text-gfx laid-out py font-size
                              (if vertical? (fn [{:keys [width]}] (+ pad-left (/ (- w pad-left pad-right width) 2))) (constantly pad-left))
                              text-col)
        ;; The link button, centered 20px in from the right edge. Original: znf with Zmf.
        icon-gfx* (when icon-match
                    (icon-gfx icon-match {:x (if (= :left icon-place) px (- w px icon-size)) :y (/ (- h icon-size) 2)
                                          :size icon-size :id (:item-id object) :color (color-of theme :text :white)}))
        link-color (or (get-in object [:data :style :color]) (get-in object [:data :inherited-style :color]) :default)
        [_ link-fill] (if (= :yellow link-color) [nil "#DBA603"] (color-of theme :bg link-color))
        link-gfx (when url
                   (let [cx (- w px 10) cy (/ h 2)]
                     [:a {:xlink-href url :target "_blank" :rel "noopener noreferrer"}
                      [:circle {:cx cx :cy cy :r 9.5 :fill "#FFFFFF" :stroke-width 1 :stroke "oklch(92% 0.011467 248)"}]
                      [:svg {:x (- cx 10) :y (- cy 10) :width 20 :height 20 :fill link-fill}
                       [:path {:d "M11.5 8H13a2 2 0 110 4h-1.5v2H13a4 4 0 000-8h-1.5v2zM8.5 8V6H7a4 4 0 100 8h1.5v-2H7a2 2 0 110-4h1.5z"}]
                       [:path {:d "M8 9h4v2H8V9z"}]]]))]
    (-> object
        (update-in [:data :content]
                   (fn [content]
                     (reduce (fn [content {:keys [id]}] (update content id assoc :rect local :text-rect local))
                             content (filter (comp seq :lines) laid-out))))
        (update :data merge
                {:rect r
                 :text-rect {:x (+ x pad-left) :y (+ y py) :width tw :height th}}
                (if (zero? level)
                  {:container-rect (or (get-in object [:data :container-rect]) r)
                   :rgfx [:g nil
                          [:rect {:x 0 :y 0 :width w :height h :rx 6 :ry 6 :data-fill bg-tok :fill bg}]
                          icon-gfx* link-gfx
                          content-gfx]}
                  {:rgfx [:g.mindmap (get-in object [:data :rgfx 1]) (get-in object [:data :rgfx 2]) icon-gfx* link-gfx content-gfx]})))))
