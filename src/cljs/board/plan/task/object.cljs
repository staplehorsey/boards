(ns board.plan.task.object
  "Card objects (object type :task): a card on a board, drawn as a rounded
  tile with its title. Original: the :task renderer ysf with wsf, rsf, Arf,
  w1, Grf and Mrf (main.js:271791, 271769, 256300-256440).
  The footer shows the badges (comments, following bell, checklist
  completion, tags) in a row and the assignee, and a deleted or archived card
  its stamp (ssf).
  A card keeps what it shows of its task in :task-ref: :tags (label and icon
  of each), :completion ({:done :total} of the checklist items of the
  description), :threads (whether the task has comment threads), :followers,
  :assigned-to, :deleted? and :archived?."
  (:require [board.object.render :as render]
            [board.text.layout :as layout]
            [clojure.string :as str]
            [items.model :as model]
            [uni.core.str-index :as str-index]
            [theme.model.token :as token]))

(def sizes
  "Card sizes: the title's font size and line height, how many lines the
  card holds and its paddings (:tail is the corner padding). Original: oxb
  (font and line), Mrf (lines), Erf and Grf (paddings)."
  {:xs {:font 13 :line 16 :lines 1 :pad {:top 4 :left 8 :bottom 24 :tail 3}}
   :s {:font 15 :line 20 :lines 1 :pad {:top 4 :left 8 :bottom 24 :tail 3}}
   :m {:font 18 :line 24 :lines 3 :pad {:top 5 :left 12 :bottom 31 :tail 6}}
   :l0 {:font 21 :line 28 :lines 6 :pad {:top 13 :left 16 :bottom 47 :tail 14}}})

(def card-width 288)

(def default-size :m)

(defn in-stack? [object] (= :stack (get-in object [:data :group-type])))

(defn card-size
  "A card's size; in a stack, the stack's. Original: w1."
  [object]
  (let [s (get-in object [:data (if (in-stack? object) :stack-size :size)])]
    (if (contains? sizes s) s default-size)))

(defn padding
  "The room around the title; the right is for the fade and the bell
  (20 + Frf + 5, Frf being the corner padding plus half a line less 10)."
  [size]
  (let [{:keys [line pad]} (sizes size)]
    (assoc pad :right (+ 20 (- (+ (:tail pad) (* 0.5 line)) 10) 5))))

(defn card-height
  "Original: Mrf."
  [size]
  (let [{:keys [line lines]} (sizes size)
        {:keys [top bottom]} (padding size)]
    (+ top (* lines line) bottom)))

(defn title-content
  "The text blocks of a card showing `title`: a card keeps its text on its task
  item (the task-ref's :title), not as content of its own."
  [title]
  (when (seq title)
    {(random-uuid) {:tag :p :idx "12" :content [title]}}))

(defn with-title-content
  "`object` with content to lay out: its own while it is being edited (the
  editor works on it), else its title's."
  [object]
  (if (seq (get-in object [:data :content]))
    object
    (assoc-in object [:data :content] (or (title-content (get-in object [:data :task-ref :title])) {}))))

(defn title-nodes
  "The title as the task item keeps it: a sorted map from a key (in the
  order of the characters, ending with this browser's site id) to each
  character. Original: the task item's :nodes."
  [title]
  (when (seq title)
    (second (reduce (fn [[prev nodes] ch]
                      (let [k (str-index/key-between prev nil)]
                        [k (assoc nodes k (str ch))]))
                    [nil (sorted-map)] title))))

(defn edit-nodes
  "The nodes of a title edited from `old` to `new`: the keys of the characters
  before and after the edit stay, those of the characters taken out go, and the
  ones put in take keys between their neighbours'. Nodes that do not spell
  `old` are made afresh. Original: the edits of the task item's :nodes."
  [nodes old new]
  (let [ks (vec (keys nodes))
        chars (mapv #(str (get nodes %)) ks)]
    (cond
      (= old new) (or nodes (title-nodes new))
      (not= (apply str chars) old) (title-nodes new)
      :else
      (let [o (vec old) n (vec new)
            pre (count (take-while true? (map = o n)))
            rest-o (- (count o) pre) rest-n (- (count n) pre)
            suf (count (take-while true? (map = (rseq (subvec o pre)) (rseq (subvec n pre)))))
            suf (min suf rest-o rest-n)
            left (when (pos? pre) (nth ks (dec pre)))
            right (when (< (+ pre (- rest-o suf)) (count ks)) (nth ks (+ pre (- rest-o suf))))
            inserted (subvec n pre (- (count n) suf))
            fresh (rest (reductions (fn [prev _] (str-index/key-between prev right)) left inserted))
            kept (concat (take pre ks) (drop (+ pre (- rest-o suf)) ks))]
        (when (seq n)
          (into (sorted-map)
                (concat (map (fn [k] [k (get nodes k)]) kept)
                        (map vector fresh (map str inserted)))))))))

;; ---------------------------------------------------------------------------
;; The description of a task: editor blocks (:p, :checklist, ...), kept on the
;; task item as :description. What a card shows of it. Original: the task's
;; description document (dG), its checklist items (Cxf, Dxf).

(defn description-blocks
  "The blocks of `description` in order: [[id block] …]."
  [description]
  (vec (sort-by (comp str :idx val) description)))

(defn description?
  "Whether the description has any text (or a checklist item). Original: the
  :description? of a task's ref."
  [description]
  (boolean (some (fn [[_ b]] (or (= :checklist (:tag b)) (not (str/blank? (layout/block-text b)))))
                 description)))

(defn completion
  "{:done :total} of the checklist items of `description`, nil without any.
  Original: the :completion of a task's ref (Dxf over Cxf)."
  [description]
  (let [items (filter #(= :checklist (:tag %)) (vals description))]
    (when (seq items)
      {:done (count (filter :checked? items)) :total (count items)})))

(defn card-color [object] (get-in object [:data :style :color] :blue))

(defn- color-pair [tok color theme]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(def ^:private bell-path
  "M4.867 12.844c.267.638.652 1.167 1.115 1.535.462.369.987.562 1.522.562.534 0 1.06-.193 1.522-.562.463-.368.847-.897 1.115-1.535M1.447 11.06a.743.743 0 0 0-.122.774.7.7 0 0 0 .255.312.68.68 0 0 0 .378.117h11.09c.134 0 .266-.04.378-.117a.7.7 0 0 0 .256-.311.74.74 0 0 0-.121-.774c-.922-.986-1.9-1.494-1.9-5.265 0-1.334-.437-2.614-1.217-3.557S8.606.766 7.503.766s-2.16.53-2.94 1.473-1.219 2.223-1.219 3.557c0 3.771-.978 4.28-1.897 5.264")

(def ^:private avatar-path
  "m15.046 15.206-.638-1.117a2.72 2.72 0 0 0-2.36-1.37h-3.88c-1.088 0-2.07.648-2.5 1.648l-.46 1.074m0 0A7.22 7.22 0 0 0 10 17.25a7.23 7.23 0 0 0 5.046-2.044 7.25 7.25 0 1 0-9.838.235Zm6.863-7.254a2.071 2.071 0 1 1-4.142 0 2.071 2.071 0 0 1 4.142 0Z")

;; ---------------------------------------------------------------------------
;; The footer's badges. Original: Zxf (what a card shows), glh (the row),
;; qsf (each one's rect), Drf (the gaps), Erf (the room around).

(def footer-pads
  "The room around a card's footer by size. Original: Erf."
  {:xs {:top 3 :right 8 :bottom 3 :left 8} :s {:top 3 :right 8 :bottom 3 :left 8}
   :m {:top 6 :right 15 :bottom 7 :left 12} :l0 {:top 14 :right 16 :bottom 15 :left 16}})

(defn- small? [size] (contains? #{:xs :s} size))

(defn chip-pad "Original: Yrf." [size] (if (small? size) 4 6))
(defn chip-icon "Original: Zrf." [size] (if (small? size) 10 12))
(defn chip-gap "Original: $rf." [size] (if (small? size) 3 4))
(defn chip-font "The chips' font size. Original: asf." [size] (case size :xs 11 :s 12 13))

(defn badge-gap
  "The space after a badge in the row. Original: Drf."
  [kind size]
  (if (contains? #{:tag :completion} kind)
    6
    (case size (:xs :s) 8 :m 10 12)))

(defn- descent [font-size] (/ font-size 6))

(defn completion-text [{:keys [done total]}] (str done "/" total))

(defn badges
  "The badges a card shows, in order: its comments ([:comments unread], when
  the task has threads), [:following] when `user-id` follows it,
  [:completion {:done :total}] and a [:tag {:label :icon-name}] for each of
  its tags; none for a deleted or archived card. `unread` is the unread
  comments of the task's most unread thread, nil without threads.
  Original: Zxf."
  [object {:keys [user-id unread]}]
  (let [ref (get-in object [:data :task-ref])]
    (when-not (or (:deleted? ref) (:archived? ref))
      (let [completion (:completion ref)]
        (vec (concat
              (when (some? unread) [[:comments unread]])
              (when (and user-id (contains? (set (:followers ref)) user-id)) [[:following]])
              (when (pos? (:total completion 0)) [[:completion completion]])
              (map (fn [t] [:tag t]) (:tags ref))))))))

(defn badge-size
  "The width and height of `badge` at card `size`, `measure` giving the width
  of a text at a font size. Original: qsf."
  [[kind arg] size measure]
  (let [chip (fn [text extra]
               (let [fs (chip-font size) pad (chip-pad size)]
                 {:width (+ (measure text fs) (* 2 pad) extra)
                  :height (+ (- fs (descent fs)) (* 2 pad))}))]
    (case kind
      :comments {:width 17 :height 17}
      :following {:width 15 :height 17}
      :completion (chip (completion-text arg) (+ 10 4))
      :tag (chip (:label arg) (+ (chip-icon size) (chip-gap size))))))

(defn footer-rect
  "The room the badges have: the card's width less its left padding, as high
  as the footer. Original: Hrf."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {:keys [top bottom left]} (footer-pads (card-size object))
        h (+ top 18 bottom)]
    {:x (+ x left) :y (- (+ y height) h) :width (- width left) :height h}))

(defn layout-badges
  "[[badge rect] …] for the badges that fit in the footer, left to right.
  Original: glh."
  [object badges measure]
  (let [size (card-size object)
        m (footer-rect object)
        {:keys [top]} (footer-pads size)]
    (loop [todo badges x (:x m) out []]
      (if-let [[kind :as badge] (first todo)]
        (let [r (assoc (badge-size badge size measure) :x x :y (+ (:y m) top))]
          (if (and (<= (:x m) (:x r)) (<= (:y m) (:y r))
                   (<= (+ (:x r) (:width r)) (+ (:x m) (:width m)))
                   (<= (+ (:y r) (:height r)) (+ (:y m) (:height m))))
            (recur (rest todo) (+ x (:width r) (badge-gap kind size)) (conj out [badge r]))
            out))
        out))))

(def ^:private comment-path
  "M3 0.75H14C15.2426 0.75 16.25 1.75736 16.25 3V10C16.25 11.2426 15.2426 12.25 14 12.25H10.2441L10.041 12.4062L5.50977 15.9102C5.34548 16.0372 5.10652 15.9205 5.10645 15.7129V12.25H3C1.75736 12.25 0.75 11.2426 0.75 10V3C0.75 1.75736 1.75736 0.75 3 0.75Z")

(def ^:private done-path
  "M7 14A7 7 0 1 0 7 0a7 7 0 0 0 0 14Zm-.97-3.97 5-5a.75.75 0 1 0-1.06-1.06L5.5 8.439l-1.47-1.47a.75.75 0 0 0-1.06 1.06l2 2a.746.746 0 0 0 1.06 0Z")

(def ^:private chip-font-family "Dinsical, system-ui, sans-serif")

(defn- text-at [x y attrs text]
  [:text (merge {:x x :y y :font-family chip-font-family} attrs) text])

(defn- chip-frame [rect size color theme]
  (let [[border-tok border] (color-pair :card-tag-border color theme)]
    [:rect {:fill :none :height (:height rect) :rx 3 :ry 3 :stroke-width 1 :width (:width rect)
            :data-stroke border-tok :stroke border}]))

(defn badge-gfx
  "One badge drawn in its `rect`. Original: Vrf, Wrf, gsf and esf."
  [[kind arg] rect size color theme]
  (let [[badge-tok badge] (color-pair :card-badge color theme)
        [text-tok text-col] (color-pair :card-tag-text color theme)
        [icon-tok icon-col] (color-pair :card-tag-icon color theme)
        [border-tok border] (color-pair :card-tag-border color theme)
        {:keys [x y width height]} rect
        pad (chip-pad size) fs (chip-font size)
        chip-y (+ y (if (small? size) -1 -4))]
    (case kind
      :comments
      [:g
       [:rect {:x x :y y :width width :height height :fill-opacity 0}]
       [:path {:stroke-width 1.5 :transform (str "translate(" x " " y ")") :fill :none :d comment-path
               :data-stroke badge-tok :stroke badge}]
       (when (pos? arg)
         (text-at (+ x (/ width 2)) (+ y (/ height 2) 1.5)
                  {:text-anchor :middle :font-size 10 :font-weight :bold :data-fill badge-tok :fill badge}
                  (str arg)))]

      :following
      [:g {:transform (str "translate(" x " " y ")")}
       [:path {:d bell-path :stroke-width 1.5 :fill :none :data-stroke badge-tok :stroke badge}]]

      :completion
      (let [{:keys [done total]} arg
            ring (chip-icon size) stroke 2.5
            r (/ (- ring stroke) 2) circ (* 2 js/Math.PI r)
            done? (= done total)
            ry (* 0.5 (- height ring))]
        [:g {:transform (str "translate(" x " " chip-y ")")}
         (chip-frame rect size color theme)
         (if done?
           [:g {:transform (str "translate(" pad "," ry ") scale(" (/ ring 14) ")")}
            [:path {:fill-rule "evenodd" :clip-rule "evenodd" :d done-path :data-fill icon-tok :fill icon-col}]]
           [:g {:transform (str "translate(" pad "," ry ") rotate(-90 " (/ ring 2) " " (/ ring 2) ")")}
            [:circle {:cx (/ ring 2) :cy (/ ring 2) :r r :fill :none :stroke-width stroke
                      :data-stroke border-tok :stroke border}]
            (when (pos? done)
              [:circle {:cx (/ ring 2) :cy (/ ring 2) :r r :fill :none :stroke-width stroke
                        :stroke-dasharray (str circ) :stroke-dashoffset (- circ (* (/ done total) circ))
                        :data-stroke icon-tok :stroke icon-col}])])
         (text-at (+ pad ring (chip-gap size)) (- height pad)
                  {:font-size fs :data-fill text-tok :fill text-col} (completion-text arg))])

      :tag
      (let [icon (chip-icon size)]
        [:g {:transform (str "translate(" x " " chip-y ")")}
         (chip-frame rect size color theme)
         (text-at (+ pad icon (chip-gap size)) (- height pad)
                  {:font-size fs :data-fill text-tok :fill text-col} (:label arg))]))))

;; ---------------------------------------------------------------------------
;; The deleted and archived stamps. Original: ssf, with Irf for where it sits.

(defn stamp
  "What stamp a card has: [text color-key], or nil. Original: ysf."
  [object]
  (let [ref (get-in object [:data :task-ref])]
    (cond (:deleted? ref) ["DELETED" "oklch(60% 0.1775 16)"]
          (:archived? ref) ["ARCHIVED" :card-bg])))

(defn stamp-pads
  "The room kept clear around the stamp. Original: Irf."
  [size]
  (let [{:keys [left]} (footer-pads size)]
    {:top (case size (:xs :s) 8 :m 12 15) :left left}))

(defn stamp-text-top
  "How far below the card's top the title starts under a stamp: the room
  the stamp takes (Jrf) less the line's own spare room. Original: ysf, qpc."
  [size]
  (let [{:keys [font line]} (sizes size)
        bottom (case size (:xs :s) 5 :m 5 13)]
    (+ (:top (stamp-pads size)) (if (small? size) 16 20) bottom (- font line))))

(defn stamp-gfx
  "The stamp: its letters spaced out in white pill at the card's top left.
  `measure` gives a text's width at a font size. Original: ssf."
  [object theme measure]
  (when-let [[word color] (stamp object)]
    (let [size (card-size object)
          {:keys [x y]} (get-in object [:data :rect])
          pads (stamp-pads size)
          text (apply str (interpose " " word))
          g (if (small? size) 4 5)
          fs 11
          th (- fs (descent fs))
          tw (measure text fs)
          bx (+ x (:left pads)) by (+ y (:top pads))
          [col-tok col] (if (string? color)
                          [nil color]
                          (color-pair color (card-color object) theme))]
      [:g
       [:rect {:x bx :y by :width (+ tw (* 2 g)) :height (+ th (* 2 g)) :rx 3 :ry 3 :fill "#FFFFFF"}]
       (text-at (+ bx g) (+ by g th)
                (cond-> {:font-size fs :font-weight :bold :fill col} col-tok (assoc :data-fill col-tok))
                text)])))

(defn footer
  "The footer: the badges in a row, the assignee button and the fade the
  text goes under. Original: the footer badges (elh) and the assignee (lsf, isf)."
  [object {:keys [theme user-id initials unread measure]} {:keys [x y width height left bottom tail]} short bg-tok bg]
  (let [color (card-color object)
        size (card-size object)
        ref (get-in object [:data :task-ref])
        row (layout-badges object (badges object {:user-id user-id :unread unread}) (or measure (fn [t fs] (* 0.55 fs (count t)))))
        assignee (:assigned-to ref)
        fade-id (str "fade-" short)
        mask-id (str "mask-" short)
        footer-clip (str short "-clip")
        a (- (:right (padding size)) 25)
        ax (- (+ x width) 20 a)
        ay (+ y a)]
    [:g
     [:clipPath {:id footer-clip}
      [:rect {:x (+ x left -1) :y (- (+ y height) bottom) :width (- width left) :height (dec bottom) :rx 3 :ry 3}]]
     [:g {:clip-path (str "url(#" footer-clip ")")}
      (for [[i [badge rect]] (map-indexed vector row)]
        ^{:key i} (badge-gfx badge rect size color theme))
      [:defs [:linearGradient {:id fade-id}
              [:stop {:offset "0%" :stop-opacity 0 :data-stop-color bg-tok :stop-color bg}]
              [:stop {:offset "100%" :stop-opacity 1 :data-stop-color bg-tok :stop-color bg}]]]
      [:rect {:x (- (+ x width) left) :width left :y (- (+ y height) bottom) :height bottom
              :fill (str "url(#" fade-id ")") :rx 3 :ry 3}]]
     (when-not (or (:deleted? ref) (:archived? ref))
       (let [[badge-tok badge] (color-pair :card-badge color theme)]
         [:g
          [:defs [:linearGradient {:id mask-id :gradientUnits "userSpaceOnUse" :x1 (- ax 15) :x2 (+ x width) :y1 ay :y2 ay}
                  [:stop {:offset 0 :stop-opacity 0 :data-stop-color bg-tok :stop-color bg}]
                  [:stop {:offset 0.3 :data-stop-color bg-tok :stop-color bg}]]]
          [:rect {:x (- ax 15) :y ay :height 20 :width (- (+ x width) (- ax 15)) :fill (str "url(#" mask-id ")")}]
          (if assignee
            [:g
             [:circle {:cx (+ ax 10) :cy (+ ay 10) :r 10 :fill "oklch(0.85 0.019119 248)"}]
             [:text {:x (+ ax 10) :y (+ ay 14) :text-anchor "middle" :font-size 11 :font-weight 500
                     :font-family "Dinsical, system-ui, sans-serif" :fill "#FFFFFF"}
              (or (when initials (initials assignee)) "L")]]
            [:path {:transform (str "translate(" ax " " ay ")") :d avatar-path :fill "none" :stroke-width 1.5
                    :data-stroke badge-tok :stroke badge}])]))
     (stamp-gfx object theme (or measure (fn [t fs] (* 0.55 fs (count t)))))]))


(defmethod render/render-object :task [object {:keys [theme] :as ctx}]
  (let [{:keys [x y]} (get-in object [:data :rect])
        size (card-size object)
        {:keys [font]} (sizes size)
        {:keys [top left right bottom]} (padding size)
        width (if (in-stack? object) (get-in object [:data :rect :width]) card-width)
        height (card-height size)
        color (card-color object)
        [bg-tok bg] (color-pair :card-bg color theme)
        [border-tok border] (color-pair :card-border color theme)
        ;; In a stack the border is mixed with the stack's white.
        border-tok (if (in-stack? object) (str border-tok "+white") border-tok)
        text-col (color-pair :card-text color theme)
        short (model/short-id (:item-id object))
        clip-id (str "clip-path-" short)
        fade-id (str "overflow-mask-" short)
        text-w (- width left right)
        laid-out (render/lay-out (with-title-content object) font text-w)
        tx (+ x left)
        ty (if (stamp object) (+ y (stamp-text-top size)) (+ y top))
        fade-x (- (+ x width) right)]
    (if (get-in object [:data :overflow?])
      ;; A card past the stack's slots is not drawn; the stack shows it in its panel.
      (-> object (assoc-in [:data :rect] {:x x :y y :width 0 :height 0}) (update :data dissoc :gfx :text-rect))
    (-> object
        (assoc-in [:data :rect] {:x x :y y :width width :height height})
        (assoc-in [:data :size] size)
        (assoc-in [:data :text-rect] {:x tx :y ty :width text-w :height (- height top bottom)})
        (assoc-in [:data :gfx]
                  [:g
                   [:rect {:x x :y y :width width :height height :rx 3 :ry 3
                           :data-fill bg-tok :fill bg :data-stroke border-tok :stroke border}]
                   [:clipPath {:id clip-id}
                    [:rect {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2) :rx 3 :ry 3}]]
                   [:g {:clip-path (str "url(#" clip-id ")")}
                    [:g (render/text-gfx laid-out ty font (constantly tx) text-col) nil]
                    [:g
                     [:linearGradient {:id fade-id :gradientUnits "userSpaceOnUse" :x1 fade-x :x2 (+ x width) :y1 y :y2 y}
                      [:stop {:offset 0 :stop-opacity 0.1 :data-stop-color bg-tok :stop-color bg}]
                      [:stop {:offset 0.5 :stop-opacity 0.75 :data-stop-color bg-tok :stop-color bg}]
                      [:stop {:offset 0.75 :stop-opacity 1 :data-stop-color bg-tok :stop-color bg}]]
                     [:rect {:x fade-x :y y :width right :height height :fill (str "url(#" fade-id ")") :rx 3 :ry 3}]]]
                   ])))))

(defn footer-gfx
  "The footer drawn over `object` (not part of its gfx)."
  [object ctx]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        size (card-size object)
        {:keys [left bottom]} (padding size)
        color (card-color object)
        [bg-tok bg] (color-pair :card-bg color (:theme ctx))]
    (footer object ctx {:x x :y y :width width :height height :left left :bottom bottom :tail (:tail (:pad (sizes size)))}
            (model/short-id (:item-id object)) bg-tok bg)))
