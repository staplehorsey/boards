(ns board.clipboard.apps.lucid.mockup
  "The wireframe components the interface blocks of Lucidchart's mockups are (see board.clipboard.apps.lucid.widgets):
  a button, an input, tabs, a table, a dialog, a window, a phone, ... each made of what the board has of them, in the
  rect of the block: buttons, inputs, dropdowns, tabs, checkboxes, switches, sliders, frames, tables, texts and shapes.
  A widget may be made of several objects (a dialog and its buttons, a calendar and its days): the first is its
  object and the others its parts.
  Original: GOf with H0, GMf, MMf, ENf, JNf, KNf, LNf, MNf, $Nf, ZMf, cNf, oNf, pNf, qNf, rNf, sNf, uNf, vNf, xNf,
  yMf, yNf, ANf, WMf and KSf with ZNf and YNf (main.js:262248-262645, 263578-263588)."
  (:require [board.clipboard.apps.build :as build]
            [board.clipboard.apps.lucid.common :as common]
            [board.clipboard.apps.lucid.kinds :as kinds]
            [board.clipboard.apps.palette :as palette]
            [board.clipboard.apps.table :as table]
            [board.frame.model :as frame]
            [board.movable.state.add :as movable-add]
            [board.object.render :as render]
            [board.table.render :as table-render]
            [board.text.layout :as layout]
            [board.text.state :as text-state]
            [board.wireframe.element.model :as wireframe]
            [clojure.string :as str]
            [geom.rect :as rect]
            [uni.core.str-index :as str-index]))

;; ---------------------------------------------------------------------------
;; Sizes

(def ^:private button-heights
  "How tall a button, an input, ... of each text size is. Original: FNf."
  [[:xs 24] [:s 32] [:m 40] [:l0 48] [:l1 60] [:l2 76]])

(def ^:private toggle-heights
  "How tall a switch of each size is. Original: mOf."
  [[:xs 20] [:s 24] [:m 28] [:l0 32] [:l1 36] [:l2 40]])

(defn- size-near
  "The text size of `sizes` ([size height]) whose height is nearest `px`. Original: yMf."
  [sizes px]
  (first (apply min-key #(js/Math.abs (- (second %) px)) sizes)))

(defn- line-height [size] (layout/line-height (render/text-font-sizes size)))

(def ^:private tab-padding
  "The space round the text of a tab, by size: [round the text and icon, round the text]. Original: Pji, Mji, Tji."
  {:icon-padding {:xs 4 :s 5 :m 5 :l0 5 :l1 7 :l2 9}
   :icon-height {:xs 20 :s 24 :m 24 :l0 24 :l1 32 :l2 40}
   :text-padding {:xs 6 :s 8 :m 10 :l0 10 :l1 12 :l2 14}})

(defn- tab-height
  "How tall the tabs of text size `size` are (with icons when `icons?`). Original: ANf."
  [size icons?]
  (let [line (line-height size)]
    (if icons?
      (+ (* 2 (get-in tab-padding [:icon-padding size])) (get-in tab-padding [:icon-height size]) line 4)
      (+ (* 2 (get-in tab-padding [:text-padding size])) line 4))))

;; ---------------------------------------------------------------------------
;; Icons

(def ^:private library-names
  "The names of the icons of Lucid's UI blocks in the library of the board. Original: OMf."
  {"trash" "trash" "dislike" "thumb-down" "collapse" "ctrl-up" "back" "arrow-left" "calendar" "calendar" "next" "ctrl-right"
   "warning" "exclamation-mark" "copy" "copy" "cancel" "e-remove" "delete" "trash" "settings" "settings-gear" "expand" "ctrl-down"
   "image" "img" "paste" "copy" "download" "download" "sharing" "share" "like" "like" "new" "add" "error" "alert-circle-exc"
   "email" "email" "refresh" "refresh" "undo" "restore" "forward" "arrow-right" "check" "check" "previous" "ctrl-left"
   "help" "question-mark" "information" "info" "cut" "cut" "search" "zoom-2"})

(def ^:private accessory-icons {:disclosure "ctrl-right" :check "check" :info "info"})

(def ^:private chart-icons
  {:bar-chart "chart-bar-32" :column-chart "chart-bar-32" :line-chart "chart-growth" :pie-chart "chart-pie-36"})

(defn- library-icon
  "The icon of the library that `name` is, else the app icon. `shipped?`: whether the library has an icon.
  Original: WMf."
  [shipped? name]
  (let [n (get library-names name name)]
    (if (shipped? n) n "app")))

;; ---------------------------------------------------------------------------
;; Content

(defn- paragraph
  "A paragraph of `text` (bold when `bold?`), with the attributes `attrs` of its block."
  ([text] (paragraph text nil nil))
  ([text bold?] (paragraph text bold? nil))
  ([text bold? attrs] {:text text :bold? bold? :attrs attrs}))

(defn- content-of
  "The content of the paragraphs `paras`, one block each, in order."
  [paras]
  (second (reduce (fn [[prev out] {:keys [text bold? attrs]}]
                    (let [k (str-index/key-between prev nil)]
                      [k (assoc out (random-uuid)
                                (merge {:tag :p :idx k :content (cond (str/blank? text) [] bold? [[:b text]] :else [text])} attrs))]))
                  [nil {}] paras)))

(defn- with-paragraphs [object paras] (assoc-in object [:data :content] (content-of paras)))

(defn- restricted-content
  "The content of the paragraphs `paras` for an object of `type`: the blocks and marks it has. Original: LD."
  [paras type]
  (let [content (update-vals (build/blocks-content (mapv (fn [{:keys [text bold?]}]
                                                           {:tag :p :indent 0 :leaves (if (str/blank? text) [] [{:text text :marks (if bold? [:b] [])}])})
                                                         paras)
                                                   type)
                             #(dissoc % :indent))
        ids (map key (sort-by (comp str :idx val) content))]
    ;; A bold line with nothing in it is a bold mark with nothing in it.
    (reduce (fn [content [id {:keys [text bold?]}]] (if (and bold? (str/blank? text)) (assoc-in content [id :content] [[:b]]) content))
            content (map vector ids paras))))

;; ---------------------------------------------------------------------------
;; Objects

(defn- fitted
  "`object` in `rect`. Original: GMf."
  [object rect]
  (-> object (build/placed rect 0) (update :data dissoc :angle)))

(defn- element
  "A new wireframe component `el` in `rect`, with the data `extra` over its defaults. Original: H0."
  [db file-id el rect extra]
  (let [type (get wireframe/placeable el)]
    (-> (movable-add/new-unstyled-object db {:type type :element el} file-id)
        ;; What has no text to say still has the content the editor gives it.
        (update :data #(cond-> % (and (contains? #{:w-shape :w-pattern :w-toggle} type) (not (contains? % :content))) (assoc :content nil)
                             (and (= :w-slider type) (not (contains? % :content))) (assoc :content (movable-add/block))))
        (update :data merge extra)
        (fitted rect))))

(defn- shape-box
  "A shape of `shape-type` in `rect`, with the text `paras`, drawn in `color` (outlined)."
  [db file-id rect paras {:keys [color valign size] :or {color :white valign :top size :s}}]
  (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :rect} file-id)
      (fitted rect)
      (update-in [:data :style] assoc :color color :deco :outline)
      (update-in [:data :style] dissoc :no-fill?)
      (assoc-in [:data :style :text-align] :left)
      (assoc-in [:data :style :vertical-align] valign)
      (text-state/set-font-size size)
      (assoc-in [:data :content] (restricted-content paras :shape))))

(defn- text-box
  "A text in `rect` with the text `paras`, aligned and sized as `opts` say. Original: oNf."
  [db file-id rect paras {:keys [align size]}]
  (cond-> (-> (movable-add/new-object db {:type :text} file-id) (fitted rect))
    align (assoc-in [:data :style :text-align] align)
    size (text-state/set-font-size size)
    true (assoc-in [:data :content] (restricted-content paras :text))))

(defn- one-line
  "`rect` made the height of one line of text of `size`, in the middle of it. Original: rNf with qNf."
  [rect size]
  (let [h (line-height size)]
    (assoc rect :y (+ (:y rect) (/ (- (:height rect) h) 2)) :height h)))

(defn- filled-box
  "A rectangle in `rect` filled with `color`. Original: uNf."
  [db file-id rect color]
  (element db file-id :rect rect {:style {:deco :fill :color color}}))

(defn- icon-object
  "A wireframe icon in `rect`. Original: sNf."
  [db file-id shipped? rect name]
  (-> (movable-add/new-unstyled-object db {:type :w-icon} file-id)
      (assoc-in [:data :icon-name] (library-icon shipped? name))
      (assoc-in [:data :style :color] :default)
      (fitted rect)))

(defn- tab-paragraphs
  "The paragraphs of tabs with the `selected` one marked. Original: ENf."
  [labels selected]
  (vec (map-indexed (fn [i label] (paragraph label false (when (= i selected) {:state :selected}))) labels)))

(defn- split-across
  "`rect` cut into `n` parts side by side. Original: yNf."
  [{:keys [x y width height]} n]
  (let [w (/ width n)]
    (mapv (fn [i] {:x (+ x (* i w)) :y y :width w :height height}) (range n))))

(defn- options-object
  "The component `el` (a checkbox or a radio button) of the options in `rect`. Original: JNf."
  [db file-id el rect options]
  (let [h (/ (:height rect) (max 1 (count options)))]
    (with-paragraphs (element db file-id el rect {:size (size-near button-heights h)})
      (mapv (fn [{:keys [label checked?]}] (paragraph label false {:state (if checked? :selected :normal)})) options))))

(defn- fits-table?
  "Whether a table of `rows` fits in `rect` with its smallest text. Original: xNf."
  [{:keys [width height]} rows]
  (let [columns (reduce max 0 (map count rows))
        {:keys [line py]} (get table-render/metrics :xs)]
    (and (seq rows)
         (<= (+ (* columns 45) (* (inc columns) 2)) width)
         (<= (+ (* (count rows) (+ line (* 2 py))) (* (inc (count rows)) 2)) height))))

(defn- table-of
  "{:object :items} of the table of the rows of texts `rows` in `rect`, the first row bold. Original: vNf."
  [db file-id rect rows]
  (let [columns (reduce max 1 (map count rows))
        widths (table/widths (:width rect) (vec (repeat columns 1)))
        rect (assoc rect :width (+ (reduce + widths) (* 2 (inc (count widths)))))]
    (table/make db file-id rect widths {:head-style {:deco :hide :color :white} :table-style {:deco :outline}} (vec rows)
                (fn [row ri _ ci _]
                  (let [text (get row ci "")]
                    (if (str/blank? text)
                      {}
                      {:blocks (update-vals (build/cell-content [{:tag :p :indent 0 :leaves [{:text text :marks (if (zero? ri) [:b] [])}]}])
                                            #(dissoc % :indent))}))))))

(defn- dialog-objects
  "{:object :parts} of a dialog in `rect`: its title and text in a box, its buttons along the bottom. Original: KNf."
  [db file-id {:keys [x y width height] :as rect} {:keys [title text buttons]}]
  (let [labels (filterv seq buttons)
        w (min 112 (max 56 (/ width 4)))
        paras (cond-> []
                title (conj (paragraph title true))
                text (conj (paragraph text))
                (not (or title text)) (conj (paragraph "")))]
    {:object (shape-box db file-id rect paras {})
     :parts (vec (map-indexed (fn [i label]
                                (with-paragraphs (element db file-id :button {:x (- (+ x width) (* (- (count labels) i) (+ w 8)))
                                                                              :y (- (+ y height) 24 8) :width w :height 24}
                                                          {:size :xs})
                                  [(paragraph label)]))
                              labels))}))

(defn- frame-object
  "A frame of `frame-type` in `rect`, titled `title`, with the data `extra`. Original: LNf."
  [db file-id frame-type rect title extra]
  (-> (movable-add/new-unstyled-object db {:type :frame} file-id)
      (update :data dissoc :section :clip-content :style)
      (update :data merge {:frame-type frame-type :content nil} extra)
      (assoc-in [:data :rect] (rect/round-out rect))
      (assoc-in [:data :text] (or title ""))))

(defn- device-object
  "A frame of the device a mockup's device block is, round the screen `rect` of the block, else a plain frame.
  Original: $Nf."
  [db file-id {:keys [x y width height] :as rect} {:keys [family landscape? screen]}]
  (let [frame-type (get {:iphone :iphone-8 :ipad :ipad :android :android} family)
        screen-rect {:x (+ x (* (:x screen) width)) :y (+ y (* (:y screen) height)) :width (* (:w screen) width) :height (* (:h screen) height)}
        {sx :x sy :y sw :width sh :height} screen-rect]
    (if (and frame-type
             (< (js/Math.abs (dec (/ (if landscape? (* (:h screen) height) (* (:w screen) width))
                                     (let [{:keys [left right]} (get frame/screen-insets frame-type)]
                                       (- (:width (get frame/frame-sizes frame-type)) left right)))))
                0.01))
      (let [probe (frame-object db file-id frame-type screen-rect "" (when landscape? {:orientation :landscape}))
            {:keys [left top right bottom]} (frame/frame-insets probe)
            b (:width (get frame/frame-sizes frame-type))
            r (if landscape?
                {:x (- sx left) :y (- (+ sy (/ sh 2)) (/ b 2)) :width (+ sw left right) :height b}
                {:x (- (+ sx (/ sw 2)) (/ b 2)) :y (- sy top) :width b :height (+ sh top bottom)})]
        (assoc-in probe [:data :rect] (rect/round-out r)))
      (frame-object db file-id :plain screen-rect "" nil))))

;; ---------------------------------------------------------------------------
;; The widgets

(defn widget-objects
  "{:object :parts :items} of the widget `widget` in `rect` for the board `file-id`, nil when it makes none.
  `shipped?` says whether the icon library has an icon; `fill` is the fill of the block. Original: GOf."
  [db file-id theme shipped? widget {:keys [x y width height] :as rect} fill]
  (let [{:keys [label labels text selected axis options items icon value]} widget
        el (fn [kind rect extra] (element db file-id kind rect extra))
        box (fn [rect paras opts] (shape-box db file-id rect paras opts))
        text-at (fn [rect paras opts] (text-box db file-id rect paras opts))
        para1 (fn [s] [(paragraph (or s ""))])]
    (case (:widget widget)
      :button {:object (with-paragraphs (el :button rect {:size (size-near button-heights height)}) (para1 label))}
      :button-group (let [vertical? (= :vertical axis)]
                      {:object (with-paragraphs (el (if vertical? :v-tabs :h-tabs) rect
                                                    {:size (size-near button-heights (if vertical? (/ height (max 1 (count labels))) height))})
                                 (tab-paragraphs labels selected))})
      :input {:object (with-paragraphs
                        (el :input rect (cond-> {:size (size-near button-heights height) :filled true}
                                          (contains? #{:search :calendar} icon)
                                          (assoc :icon-name (library-icon shipped? (name icon))
                                                 :icon-placement (if (= :search icon) :left :right))))
                        (para1 text))}
      :select {:object (with-paragraphs (el :dropdown rect {:size (size-near button-heights height)}) (para1 text))}
      (:checkboxes :radios)
      (let [kind (if (= :checkboxes (:widget widget)) :checkbox :radio-button)
            options (if (= :radios (:widget widget))
                      (let [chosen (first (keep-indexed (fn [i o] (when (:checked? o) i)) options))]
                        (vec (map-indexed (fn [i o] (assoc o :checked? (= i chosen))) options)))
                      options)]
        (if (and (= :horizontal axis) (< 1 (count options)))
          (let [objects (mapv (fn [r o] (options-object db file-id kind r [o])) (split-across rect (count options)) options)]
            {:object (first objects) :parts (vec (rest objects))})
          {:object (options-object db file-id kind rect options)}))
      :toggle {:object (el :toggle rect {:size (size-near toggle-heights height) :state (if (:on? widget) :selected :unselected)})}
      :slider (if (= :vertical axis)
                {:object (filled-box db file-id rect :light-gray)}
                {:object (el :slider rect {:size (size-near button-heights height) :pos value})})
      :progress {:object (el :progress-bar rect {:size (size-near button-heights height) :pos value})}
      :scrollbar {:object (filled-box db file-id rect :light-gray)}
      :tabs (let [vertical? (= :vertical axis)
                  tab-rect (cond (not (:panel? widget)) rect
                                 vertical? (assoc rect :width (min 96 (/ width 3)))
                                 :else (assoc rect :height (min (tab-height :s false) height)))
                  tabs (with-paragraphs (el (if vertical? :v-tabs :h-tabs) tab-rect {:size :s}) (tab-paragraphs labels selected))]
              (if (:panel? widget)
                {:object (el :rect (if vertical?
                                     (assoc rect :x (+ x (:width tab-rect)) :width (- width (:width tab-rect)))
                                     (assoc rect :y (+ y (:height tab-rect)) :height (- height (:height tab-rect))))
                             nil)
                 :parts [tabs]}
                {:object tabs}))
      :links (if (= :menu (:style widget))
               {:object (with-paragraphs (el :h-tabs rect {:size (size-near button-heights height)}) (tab-paragraphs labels selected))}
               {:object (text-at rect [(paragraph (str/join (case (:style widget) :breadcrumbs " / " :bar " | " " ") (remove str/blank? labels)))] nil)})
      :menu {:object (box rect (mapv (fn [{:keys [label shortcut separator? checked? chosen?]}]
                                       (if separator?
                                         (paragraph "")
                                         (paragraph (str (cond checked? "✓ " chosen? "• " :else "") label (when shortcut (str "  ·  " shortcut))))))
                                     items)
                           {})}
      :list {:object (box rect (into (if (:header widget) [(paragraph (:header widget) true)] []) (map paragraph) items) {})}
      :tree {:object (box rect (mapv (fn [{:keys [label depth folder? open? checked?]}]
                                       (paragraph (str (apply str (repeat depth "    "))
                                                       (cond folder? (if open? "▾ " "▸ ") (some? checked?) (if checked? "☑ " "☐ ") :else "")
                                                       label)))
                                     items)
                           {})}
      :accordion {:object (box rect (vec (mapcat (fn [i {:keys [label content]}]
                                                   (cond-> [(paragraph label true)] (and (= i selected) (seq content)) (conj (paragraph content))))
                                                 (range) (:panels widget)))
                               {})}
      :table (if-let [rows (not-empty (:rows widget))]
               (table-of db file-id rect rows)
               {:object (box rect (para1 "") {})})
      :calendar (let [rows (vec (:rows widget))
                      inner (assoc rect :y (+ y 24) :height (- height 24))
                      grid (when (fits-table? inner rows) (table-of db file-id inner rows))
                      c {:object (text-at (assoc rect :height 24) [(paragraph (or (:title widget) "") true)] nil)
                         :parts [(or (:object grid) (el :image inner {:icon-name (library-icon shipped? "calendar")}))]}]
                  (cond-> c grid (assoc :items (:items grid))))
      :dialog (dialog-objects db file-id rect widget)
      :tooltip {:object (with-paragraphs (el :tooltip rect nil) (para1 text))}
      :callout {:object (-> (movable-add/new-unstyled-object db {:type :shape :shape-type :ellipse} file-id)
                            (fitted rect)
                            (update-in [:data :style] assoc :color :yellow :deco :fill)
                            (update-in [:data :style] dissoc :no-fill?)
                            (text-state/set-font-size :s)
                            (assoc-in [:data :content] (restricted-content (para1 text) :shape)))}
      :icon {:object (icon-object db file-id shipped? rect (:name widget))}
      :media (let [kind (:kind widget)
                   object (case kind
                            :map (el :map rect nil)
                            (:video :webcam) (el :video rect nil)
                            :audio (el :image rect {:icon-name (library-icon shipped? "play-68")})
                            :keyboard (el :image rect {:icon-name (library-icon shipped? "keyboard")})
                            (el :image rect (if-let [i (get chart-icons kind)] {:icon-name (library-icon shipped? i)} nil)))]
               (cond-> {:object object}
                 (seq label) (assoc :parts [(text-at (assoc rect :height 24) [(paragraph label)] nil)])))
      :text {:object (if (:border? widget)
                       (box rect (para1 text) {})
                       (text-at rect (para1 text) nil))}
      :bar {:object (filled-box db file-id rect (if (= :action (:kind widget)) :default :light-gray))}
      :divider {:object (let [mx (+ x (/ width 2)) my (+ y (/ height 2))]
                          (if (= :vertical axis)
                            (kinds/line-object db file-id {:x mx :y y} {:x mx :y (+ y height)})
                            (kinds/line-object db file-id {:x x :y my} {:x (+ x width) :y my})))}
      :media-controls {:object (el :image rect {:icon-name (library-icon shipped? "play-68")})}
      :swatch {:object (filled-box db file-id rect
                                   (or (when-let [css (some-> fill common/visible-color :css)] (:key (palette/match theme css [:own :tint])))
                                       :light-gray))}
      :captcha {:object (box rect (para1 text) {})}
      :toolbar {:object (el :rect rect nil)}
      :window (if (= :dialog (:kind widget))
                (dialog-objects db file-id rect (assoc widget :buttons []))
                {:object (frame-object db file-id :desktop rect (or (:title widget) (:url widget)) nil)})
      :device {:object (device-object db file-id rect widget)}
      :cell (let [{:keys [title subtitle detail detail-side accessory]} widget
                  size (min 20 height)
                  accessory-icon (when accessory
                                   (icon-object db file-id shipped? {:x (- (+ x width) size 8) :y (+ y (/ (- height size) 2)) :width size :height size}
                                                (get accessory-icons accessory)))
                  right? (and detail (= :right detail-side))
                  paras (cond subtitle [(paragraph (or title "")) (paragraph subtitle)]
                              (and detail (= :left detail-side)) [(paragraph (str detail "  " (or title "")))]
                              :else [(paragraph (or title ""))])
                  detail-text (when right?
                                (text-at (one-line {:x (+ x (/ width 2)) :y y :width (- (/ width 2) (if accessory-icon (+ size 8 8) 8)) :height height} :s)
                                         [(paragraph detail)] {:align :right :size :s}))]
              {:object (box rect paras {:valign :center :size (if subtitle :xs :s)})
               :parts (cond-> [] detail-text (conj detail-text) accessory-icon (conj accessory-icon))})
      :section-break (let [h (line-height :xs)]
                       {:object (filled-box db file-id rect :light-gray)
                        :parts (cond-> []
                                 (:footer widget) (conj (text-at {:x (+ x 12) :y (+ y 4) :width (- width 12 12) :height h} [(paragraph (:footer widget))] {:size :xs}))
                                 (:header widget) (conj (text-at {:x (+ x 12) :y (- (+ y height) h 4) :width (- width 12 12) :height h} [(paragraph (:header widget))] {:size :xs})))})
      :section-header {:object (box rect (para1 text) {:color :light-gray :valign :center})}
      :text-button {:object (with-paragraphs (el :link rect {:size (size-near button-heights height)}) (para1 label))}
      :stepper (let [[a b] (split-across rect 2)
                     size (size-near button-heights height)]
                 {:object (with-paragraphs (el :button a {:size size}) [(paragraph "−")])
                  :parts [(with-paragraphs (el :button b {:size size}) [(paragraph "+")])]})
      :page-dots {:object (text-at (one-line rect :xs)
                                   [(paragraph (str/join " " (map #(if (= % selected) "●" "○") (range (:count widget)))))]
                                   {:align :center :size :xs})}
      :status-bar {:object (text-at (one-line rect :xs) [(paragraph (or (:time widget) "") true)] {:align :center :size :xs})
                   :parts (if-let [carrier (:carrier widget)]
                            [(text-at (one-line {:x (+ x 6) :y y :width (/ width 3) :height height} :xs) [(paragraph carrier)] {:size :xs})]
                            [])}
      :nav-bar (let [w (/ width 4)]
                 {:object (filled-box db file-id rect :light-gray)
                  :parts (cond-> [(text-at (one-line rect :s) [(paragraph (or (:title widget) "") true)] {:align :center :size :s})]
                           (:left widget) (conj (text-at (one-line {:x (+ x 6) :y y :width w :height height} :s)
                                                         [(paragraph (str (when (:back? widget) "‹ ") (:left widget)))] {:size :s}))
                           (:right widget) (conj (text-at (one-line {:x (- (+ x width) w 6) :y y :width w :height height} :s)
                                                          [(paragraph (:right widget))] {:align :right :size :s})))})
      :tab-bar (let [size (if (< height 52) :xs :s)
                     h (tab-height size true)]
                 {:object (with-paragraphs (el :h-mobile-tabs (assoc rect :y (- (+ y height) (max height h)) :height (max height h)) {:size size})
                            (vec (map-indexed (fn [i label] (paragraph label false {:state (if (= i selected) :selected :normal)
                                                                                    :icon-name (library-icon shipped? "star")}))
                                              labels)))})
      :picker (let [size (if (< (/ height 5) 24) :xs :s)
                    columns (:columns widget)]
                {:object (box rect (para1 "") {})
                 :parts (vec (map (fn [c next-x]
                                    (let [cx (+ x (* (:x c) width))
                                          cw (* (max 0 (- next-x (:x c))) width)
                                          rows (:rows c)
                                          h (* (count rows) (line-height size))]
                                      (text-at (assoc {:x cx :y y :width cw :height height} :y (+ y (/ (- height h) 2)) :height h)
                                               (vec (map-indexed (fn [i s] (paragraph s (= 2 i))) rows))
                                               {:align :center :size size})))
                                  columns (concat (rest (map :x columns)) [1])))})
      :area (if (seq text)
              {:object (box rect (para1 text) {})}
              {:object (el :rect rect nil)})
      nil)))
