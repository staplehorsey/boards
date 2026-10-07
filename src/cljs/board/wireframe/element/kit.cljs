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

(def color-of render/color-of)

(defn resized-width
  "A component resized keeps the width it was given and is no longer sized to
  its text. Original: the resize rules of W9e (m7b)."
  [object]
  (-> object
      (update :data dissoc :autosize)
      (assoc-in [:data :ideal-size :width] (get-in object [:data :rect :width]))))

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

(defn block-items
  "The object's option blocks in order (a label is not one), each laid out on
  its own at `px`: [{:id :laid-out :width :height}]. A component with several
  (tabs, a checkbox's options, a dropdown's) places each by itself."
  [object px]
  (for [[id block] (sort-by (comp str :idx val) (get-in object [:data :content]))
        :when (not= :title (:tag block))]
    (let [{:keys [laid-out width height]} (laid-out-text (assoc-in object [:data :content] {id block}) px nil)]
      {:id id :laid-out laid-out :width width :height height})))

(defn set-block-rects
  "`object` with the :rect and :text-rect of each of its blocks set;
  `rects` is {block-id [rect text-rect]}."
  [object rects]
  (update-in object [:data :content]
             #(reduce-kv (fn [content id [rect text-rect]] (update content id assoc :rect rect :text-rect text-rect))
                         % rects)))

(defn text-groups
  "The [:g.content …] of several blocks, each drawn at its own place:
  `parts` are {:laid-out :x :y :fill}."
  [px parts]
  (into [:g.content]
        (mapcat #(rest (render/text-gfx (:laid-out %) (:y %) px (constantly (:x %)) (:fill %))))
        parts))

(defn ensure-ideal-width
  "A component keeps the width it first had as its :ideal-size, which text
  typed later doesn't change."
  [object width]
  (update-in object [:data :ideal-size] #(or % {:width width})))

;; ---------------------------------------------------------------------------
;; Icons next to the text of a component (an :icon-name and an :icon-placement, :left or :right).

(def icon-sizes
  "An icon's size by component size. Original: Chi, qki, H$e."
  {:xs 12 :s 14 :m 16 :l0 18 :l1 24 :l2 32})

(defn icon-of
  "The icon of `object`: {:name :placement :size :margin}, or nil. `margins` is the space between
  the icon and the text by component size (each component has its own table)."
  [object margins]
  (when-let [icon-name (get-in object [:data :icon-name])]
    {:name icon-name
     :placement (get-in object [:data :icon-placement] :left)
     :size (by-size icon-sizes object)
     :margin (by-size margins object)}))

(defn icon-paddings
  "[left right] padding of a component's text with its `icon` (nil for none): `across` each side
  to begin with; the icon's side takes the icon and the space after it, or with no text, the
  icon alone with `down` + half the icon's line's spare room on both sides. Original: Z$e."
  [icon across down line-height text-empty?]
  (cond
    (nil? icon) [across across]
    text-empty? (let [side (+ down (/ (- line-height (:size icon)) 2))]
                  (if (= :right (:placement icon))
                    [side (+ side (:size icon))]
                    [(+ side (:size icon)) side]))
    :else (let [room (+ (:size icon) (:margin icon))]
            (if (= :right (:placement icon)) [across (+ across room)] [(+ across room) across]))))

(defn icon-gfx
  "The icon drawn beside `text-rect`, at height `y`, in `color` ([token css]); with no text it is
  right against the padding. nil while the icon library hasn't loaded. Original: daf (with caf)."
  [object icon {:keys [x width]} y color text-empty?]
  (when icon
    (when-let [match (render/match-icon (:name icon) (:size icon) :fill)]
      (let [margin (if text-empty? 0 (:margin icon))
            ix (if (= :right (:placement icon))
                 (+ x width margin)
                 (- x (:size icon) margin))]
        (render/icon-gfx match {:x ix :y y :size (:size icon) :id (:item-id object) :color color})))))

;; ---------------------------------------------------------------------------
;; Labels. A form component can have a label over it: a block tagged :title
;; whose key is the object's id, set small and bold above the component.

(defn label-entry
  "[id block] of the object's label, if it has one."
  [object]
  (first (filter (fn [[_ block]] (= :title (:tag block))) (get-in object [:data :content]))))

(defn- remove-label [object]
  (update-in object [:data :content] #(into {} (remove (fn [[_ block]] (= :title (:tag block)))) %)))

(defn labelled
  "`object` rendered by `render-body`, with its label (if it has one) over it:
  the body is rendered below the label (and `gap` further), then the object's
  rects grow to hold the label, whose block and text are added. `index` is
  where the body's text group is in its gfx; with `label-text-rect?` the
  object's text rect is the label's. Original: the label block of
  the form components' renderers (zO with the :title block)."
  [object {:keys [theme] :as ctx} {:keys [gap index bold-word? label-text-rect?]} render-body]
  (if-let [[label-id block] (label-entry object)]
    (let [{:keys [x y]} (get-in object [:data :rect])
          px (text-size object)
          laid (render/lay-out (assoc-in object [:data :content] {label-id block}) px nil)
          laid (cond->> laid bold-word? (map #(assoc-in % [:style :title-weight] :bold)))
          lines (mapcat :lines laid)
          label-w (layout/text-width lines)
          label-h (layout/lines-height lines)
          room (+ label-h (or gap 0))
          ideal-height (get-in object [:data :ideal-size :height])
          body (cond-> (-> (remove-label object) (update-in [:data :rect :y] + room))
                 ideal-height (assoc-in [:data :ideal-size :height] (- ideal-height room)))
          rendered (render-body body ctx)
          rect (get-in rendered [:data :rect])
          text-rect (when-not label-text-rect? (get-in rendered [:data :text-rect]))
          label-rect {:x x :y y :width label-w :height label-h}
          label-g (second (render/text-gfx laid y px (constantly x) (color-of theme :wf-label :default)))]
      (-> rendered
          (assoc-in [:data :rect] (assoc rect :y y :height (+ (:height rect) room)))
          (assoc-in [:data :text-rect] (if text-rect
                                         {:x x :y y :width (max (:width text-rect) label-w) :height (+ (:height text-rect) room)}
                                         label-rect))
          (assoc-in [:data :content label-id] (assoc block :rect label-rect :text-rect label-rect))
          (cond-> ideal-height (assoc-in [:data :ideal-size :height] ideal-height))
          (update-in [:data :gfx] (fn [gfx]
                                    (let [content (get gfx index)]
                                      (assoc gfx index (if content
                                                         (into [:g.content label-g] (rest content))
                                                         [:g.content label-g])))))))
    (render-body object ctx)))

(defn label-room
  "How far a label (and `gap` after it) pushes the component down; none
  without a label."
  [object gap]
  (if-let [[_ block] (label-entry object)]
    (+ (get-in block [:rect :height] 0) (or gap 0))
    0))
