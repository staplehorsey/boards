(ns board.wireframe.element.objects
  "The wireframe components made of a box: rectangles, circles, images,
  avatars and videos (:w-shape), buttons and links (:w-button), tags
  (:w-tag), and text inputs, text areas and dropdowns (:w-input,
  :w-dropdown): their new objects and how they draw. Original: the wireframe
  element catalog $Se (main.js:465895) and the renderers of D3, k_, I3, o_
  and t_ (main.js:505697-506900)."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.resize.state :as resize]
            [board.tool.views :as tool-views]
            [board.wireframe.element.kit :as kit]
            [theme.model]
            [geom.paper :as paper]))

;; ---------------------------------------------------------------------------
;; New objects. Original: the :qf of each catalog entry, with the block made
;; once and shared by the placements of a tool (as for shapes).

(defn text-block
  "The block a component starts with, one per component and text. Its sort
  key is the plain \"12\" (made by tz, with no site suffix)."
  [element text]
  (add/template-block [:element element]
                      #(hash-map (random-uuid) {:tag :p :idx "12" :content (if text [text] [])})))

(defmethod add/new-object-data :w-shape [{:keys [element]} _]
  (let [[shape-type style rect icon]
        (case element
          :rect [:rect {:deco :outline :color :white} {:width 240 :height 168}]
          :ellipse [:ellipse {:deco :outline :color :white} {:width 120 :height 120}]
          :image [:rect {:deco :fill :color :silver} {:width 240 :height 168} "image-02"]
          :avatar [:ellipse {:deco :fill :color :silver} {:width 48 :height 48} "single-01"]
          :video [:rect {:deco :fill :color :silver} {:width 552 :height 312} "circle-right-09"])]
    (cond-> {:object-type :w-shape :shape-type shape-type :style style :rect rect :v 91}
      icon (assoc :icon-name icon))))

(defmethod add/new-object-data :w-button [{:keys [element]} _]
  (let [link? (= :link element)]
    {:object-type :w-button :autosize true :content (text-block element (if link? "Link" "Button"))
     :icon-placement :left :state :normal :size :m
     :style {:color :default :deco (if link? :underline :fill)}
     :hitboxes nil :ref-item-deps nil :rect (if link? {:width 33 :height 24} {:width 88 :height 40}) :v 91}))

(defmethod add/new-object-data :w-tag [{:keys [element]} _]
  {:object-type :w-tag :autosize true :content (text-block element "Tag") :icon-placement :left :state :normal
   :style {:color :silver :deco :fill} :hitboxes nil :ref-item-deps nil :rect {:width 47 :height 30} :v 91})

(defmethod add/new-object-data :w-input [{:keys [element]} _]
  (let [area? (= :textarea element)]
    (cond-> {:object-type :w-input :content (text-block element nil) :icon-placement :left :state :normal :size :m
             :hitboxes nil :ref-item-deps nil
             :rect (if area? {:width 192 :height 88} {:width 192 :height 40})
             :ideal-size (if area? {:width 192 :height 88} {:width 192})
             :v 91}
      area? (assoc :multiline true))))

(defmethod add/new-object-data :w-dropdown [{:keys [element]} _]
  {:object-type :w-dropdown :content (text-block element nil) :filled true :state :normal :size :m
   :hitboxes nil :ref-item-deps nil :rect {:width 192 :height 40} :ideal-size {:width 192} :v 91})

;; A button, input, tag and dropdown open for text on being placed. Original: v3.
(doseq [t [:w-button :w-tag :w-input :w-dropdown]]
  (defmethod add-views/edit-on-add? t [_] true))

;; A resized component keeps the size it was resized to, no longer sized to
;; its content. Original: the resize rules of W9e (m7b).
(defn- resized-width [object]
  (-> object
      (update :data dissoc :autosize)
      (assoc-in [:data :ideal-size :width] (get-in object [:data :rect :width]))))

(defmethod resize/on-resize :w-button [object] (resized-width object))
(defmethod resize/on-resize :w-dropdown [object] (resized-width object))
(defmethod resize/on-resize :w-input [object]
  (cond-> (resized-width object)
    (get-in object [:data :multiline]) (assoc-in [:data :ideal-size :height] (get-in object [:data :rect :height]))))

(doseq [t [:w-shape :w-button :w-tag :w-input :w-dropdown]]
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (add-views/update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (add-views/preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (add-views/start-placement! vk e)))

;; ---------------------------------------------------------------------------
;; Drawing

(defn- shape-icon-rect
  "Where a rect or ellipse's icon goes: centered, a third of the smaller side but at least 16
  (and no bigger than that side). Original: mji."
  [{:keys [x y width height]}]
  (let [side (min width height)
        size (min (max (js/Math.round (/ side 3)) 16) side)]
    {:x (js/Math.floor (- (+ x (/ width 2)) (/ size 2))) :y (js/Math.floor (- (+ y (/ height 2)) (/ size 2)))
     :width size :height size}))

(defn- shape-icon
  "The icon of a rect or ellipse (an image, an avatar or a video component has one), or nil
  while the icon index isn't loaded. Original: the icon part of D3's renderer (QZ)."
  [object theme outline?]
  (when-let [icon-name (get-in object [:data :icon-name])]
    (let [{:keys [x y width] :as r} (shape-icon-rect (get-in object [:data :rect]))
          color (get-in object [:data :style :color] :white)]
      (when-let [match (render/match-icon icon-name width :fill)]
        (render/icon-gfx match {:x x :y y :size width :id (:item-id object)
                                :color (kit/color-of theme (if outline? :wf-shape-outline-icon :wf-shape-icon) color)})))))

(defmethod render/render-object :w-shape [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        {:keys [deco color no-fill?] :or {deco :outline color :white}} (get-in object [:data :style])
        shape-type (get-in object [:data :shape-type])
        ellipse? (= :ellipse shape-type)
        pill? (= :pill shape-type)
        outline? (not= :fill deco)
        [fill-tok fill] (kit/color-of theme (if outline? :wf-shape-outline-fill :wf-shape-fill) color)
        [stroke-tok stroke] (when outline?
                              (kit/color-of theme (if no-fill? :stroke-outline-no-fill :stroke-outline) color))
        attrs (cond-> (if (and outline? no-fill?) {:fill "rgba(0,0,0,0)"} {:data-fill fill-tok :fill fill})
                outline? (assoc :stroke stroke :data-stroke stroke-tok :stroke-width 2)
                (= :dashes deco) (assoc :stroke-dasharray "7, 6"))
        radius (/ (min width height) 2)
        shape (cond
                ellipse? [:ellipse (assoc attrs :cx (+ x (/ width 2)) :cy (+ y (/ height 2)) :rx (/ width 2) :ry (/ height 2))]
                pill? [:rect (assoc attrs :x x :y y :width width :height height :rx radius :ry radius)]
                :else [:rect (assoc attrs :x x :y y :width width :height height)])]
    (update object :data assoc
            :path (cond
                    ellipse? (render/ellipse-path r)
                    pill? (render/rounded-rect-path r radius)
                    :else (paper/path [[x y] [(+ x width) y] [(+ x width) (+ y height)] [x (+ y height)]] true))
            :gfx [:g shape (shape-icon object theme outline?)])))

(defn- centered-x
  "Where a line starts to be centered in a box at `x` of width `w`."
  [x w]
  (fn [{:keys [width]}] (+ x (/ (- w width) 2))))

(def ^:private button-padding
  "A button's space each side of its text, [across, down], by size. Original: ngn."
  {:xs [6 4] :s [12 6] :m [18 8] :l0 [24 10] :l1 [30 12] :l2 [36 14]})

(def ^:private button-icon-margin
  "The space between a button's icon and its text, by size. Original: Fhi."
  {:xs 8 :s 10 :m 10 :l0 10 :l1 14 :l2 18})

(def ^:private button-radius
  "Original: Ehi."
  {:xs 1 :s 2 :m 3 :l0 3 :l1 4 :l2 5})

(defmethod render/render-object :w-button [object {:keys [theme]}]
  ;; A button is as wide as its text and the padding of its size, a link is
  ;; as wide as its text and underlined. Original: k_ (faf, Ghi).
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        {:keys [color deco] :or {color :default deco :fill}} (get-in object [:data :style])
        link? (= :underline deco)
        outline? (= :outline deco)
        ;; A disabled button is dimmed, a filled one more than the others.
        dim (when (= :disabled (get-in object [:data :state])) {:opacity (if (= :fill deco) 0.3 0.4)})
        px (kit/text-size object)
        {:keys [laid-out width height]} (kit/laid-out-text object px nil)
        [across down] (if link? [0 0] (kit/by-size button-padding object))
        icon (kit/icon-of object button-icon-margin)
        text-empty? (not (render/has-text? object))
        [pad-l pad-r] (kit/icon-paddings icon across down (kit/line-height object) text-empty?)
        natural (+ width pad-l pad-r)
        ;; Sized to its text, unless it was resized: then as wide as its rect.
        w (if (or (get-in object [:data :autosize]) (nil? rect-w)) natural (max rect-w natural))
        h (+ height (* 2 down))
        top (+ y (/ (- h height) 2))
        ;; The text is centered between the paddings, which leave room for the icon.
        text-rect {:x (+ x pad-l (/ (- w pad-l pad-r width) 2)) :y top :width width :height height}
        rect {:x x :y y :width w :height h}
        text-col (kit/color-of theme (if (or link? outline?) :text-col :text-auto) color)
        icon-el (when icon (kit/icon-gfx object icon text-rect (- (+ y (/ h 2)) (/ (:size icon) 2)) text-col text-empty?))
        content (render/text-gfx laid-out top px (centered-x (:x text-rect) width) text-col)
        radius (kit/by-size button-radius object)
        [bg-tok bg] (kit/color-of theme :bg color)
        [ul-tok ul] (kit/color-of theme :wf-colored-element-border :default)
        [fill-tok fill] (kit/color-of theme :wf-element-bg color)
        [stroke-tok stroke] (kit/color-of theme :wf-colored-element-border color)]
    (-> object
        (kit/with-block-rects laid-out text-rect text-rect)
        (kit/ensure-ideal-width w)
        (update :data assoc
                :rect rect
                :text-rect text-rect
                :gfx (cond
                       link?
                       [:g dim [:rect {:x (:x text-rect) :y (+ y h -2) :width width :height 2 :data-fill ul-tok :fill ul}] icon-el content]
                       outline?
                       [:g dim
                        [:g
                         [:rect {:x (inc x) :y (inc y) :width (- w 2) :height (- h 2) :rx (dec radius) :ry (dec radius)
                                 :data-fill fill-tok :fill fill}]
                         [:rect {:x x :y y :width w :height h :rx radius :ry radius :fill :none :stroke-width 2
                                 :data-stroke stroke-tok :stroke stroke}]]
                        icon-el content]
                       :else
                       [:g dim
                        [:rect {:x (dec x) :y (dec y) :width (+ w 2) :height (+ h 2) :rx (inc radius) :ry (inc radius)
                                :data-fill bg-tok :fill bg}]
                        icon-el content])))))

(def ^:private tag-icon-margin
  "The space between a tag's icon and its text, by size. Original: wki."
  {:xs 4 :s 5 :m 5 :l0 5 :l1 7 :l2 9})

(def ^:private tag-padding
  "A tag's space each side of its text, [across, down], by size. Original: uki."
  {:xs [8 2] :s [10 3] :m [10 3] :l0 [10 3] :l1 [12 4] :l2 [14 5]})

(defmethod render/render-object :w-tag [object {:keys [theme]}]
  ;; A tag is as wide as its text and its padding, drawn as a pill.
  ;; Original: I3's renderer.
  (let [{:keys [x y]} (get-in object [:data :rect])
        {:keys [color deco] :or {color :silver deco :fill}} (get-in object [:data :style])
        outline? (= :outline deco)
        px (kit/text-size object)
        {:keys [laid-out width height]} (kit/laid-out-text object px nil)
        [across down] (kit/by-size tag-padding object)
        icon (kit/icon-of object tag-icon-margin)
        text-empty? (not (render/has-text? object))
        [pad-l pad-r] (kit/icon-paddings icon across down (kit/line-height object) text-empty?)
        w (+ width pad-l pad-r)
        h (+ height (* 2 down))
        text-rect {:x (+ x pad-l) :y (+ y down) :width width :height height}
        [bg-tok bg] (kit/color-of theme :bg color)
        [fill-tok fill] (kit/color-of theme :wf-element-bg color)
        [stroke-tok stroke] (kit/color-of theme :wf-colored-element-border color)
        text-col (kit/color-of theme (if outline? :text-col :text-auto) color)
        content (render/text-gfx laid-out (:y text-rect) px (centered-x (:x text-rect) width) text-col)
        icon-el (when icon (kit/icon-gfx object icon text-rect (- (+ y (/ h 2)) (/ (:size icon) 2)) text-col text-empty?))]
    (-> object
        (kit/with-block-rects laid-out text-rect text-rect)
        (update :data assoc
                :rect {:x x :y y :width w :height h}
                :text-rect text-rect
                :gfx (if outline?
                       [:g
                        [:g
                         [:rect {:x (inc x) :y (inc y) :width (- w 2) :height (- h 2) :rx (/ (- h 2) 2) :ry (/ (- h 2) 2)
                                 :data-fill fill-tok :fill fill}]
                         [:rect {:x x :y y :width w :height h :rx (/ h 2) :ry (/ h 2) :fill :none :stroke-width 2
                                 :data-stroke stroke-tok :stroke stroke}]]
                        icon-el content]
                       [:g
                        [:rect {:x (dec x) :y (dec y) :width (+ w 2) :height (+ h 2) :rx (/ (+ h 2) 2) :ry (/ (+ h 2) 2)
                                :data-fill bg-tok :fill bg}]
                        icon-el content])))))

;; A text input: a white box with a border; a text area also has a grip at
;; its corner and grows with its text; a dropdown has a chevron.
;; Original: o_ and t_'s renderers.

(def ^:private field-padding
  "A field's space each side of its text, [across, down], by size. Original: Pyf."
  {:xs [9 4] :s [11 6] :m [13 8] :l0 [15 10] :l1 [17 12] :l2 [19 14]})

(def ^:private field-radius
  "Original: Q$e."
  {:xs 1 :s 2 :m 3 :l0 3 :l1 4 :l2 5})

(def ^:private empty-text-width
  "How wide an input's empty text is, by size (as wide as the browser
  measures the original's stand-in for it)."
  {:xs 91 :s 105 :m 126 :l0 147 :l1 188 :l2 251})

(defn- state-of [object default] (get-in object [:data :state] default))

(defn- field-colors
  "The fill and border tokens of a field in its state. Original: R$e."
  [theme object]
  (let [state (state-of object :normal)
        [bg-tok bg] (kit/color-of theme (if (= :disabled state) :wf-disabled-element-bg :wf-element-bg) :default)
        [border-tok border] (kit/color-of theme (case state
                                                   :focused :wf-focused-element-border
                                                   :error :wf-error-element-border
                                                   :disabled :wf-disabled-element-border
                                                   :wf-element-border)
                                          :default)]
    {:bg-tok bg-tok :bg bg :border-tok border-tok :border border}))

(defn- box-gfx
  "The box of a field of the size of `object`. Original: R$e."
  [theme object {:keys [x y width height]}]
  (let [{:keys [bg-tok bg border-tok border]} (field-colors theme object)
        radius (kit/by-size field-radius object)]
    [:g
     [:rect {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2) :rx (dec radius) :ry (dec radius)
             :data-fill bg-tok :fill bg}]
     [:rect {:x x :y y :width width :height height :rx radius :ry radius :fill :none :stroke-width 2
             :data-stroke border-tok :stroke border}]]))

(defn- grip-gfx [theme {:keys [x y width height]}]
  (let [[tok col] (kit/color-of theme :wf-subtle-stroke :default)
        right (+ x width -7) bottom (+ y height -3)]
    [:g {:data-stroke tok :stroke col :stroke-width 1}
     [:line {:x1 right :x2 (+ right 4) :y1 bottom :y2 (- bottom 4)}]
     [:line {:x1 (- right 4) :x2 (+ right 4) :y1 bottom :y2 (- bottom 8)}]]))

(defn- text-color
  "Typed text is drawn in the placeholder color, unless the field is marked
  filled; a disabled field's text is dimmed. Original: Vyf."
  [theme object]
  (cond
    (not (get-in object [:data :filled])) (kit/color-of theme :wf-placeholder-text :default)
    (= :disabled (state-of object :normal)) (kit/color-of theme :wf-disabled-text :default)
    :else (kit/color-of theme :wf-text :default)))

(defn- caret-gfx
  "The text cursor of a focused field: at the end of filled text, at the
  start of a placeholder."
  [theme object text-box]
  (when (= :focused (state-of object :normal))
    (let [[tok col] (kit/color-of theme :wf-text :default)
          {:keys [x y width height]} text-box]
      [:rect.caret {:x (if (get-in object [:data :filled]) (+ x width) x) :y y :width 1 :height (- height 2)
                    :data-fill tok :fill col}])))

(def ^:private input-icon-margin
  "The space between an input's icon and its text, by size. Original: Qyf."
  {:xs 8 :s 10 :m 10 :l0 10 :l1 14 :l2 18})

(defn- input-icon
  "An input's icon, in its padding at the side it is placed (silver, light gray when disabled),
  centered on the first line of the text. Original: bzf with Wyf."
  [object icon theme {:keys [x y width]} across text-top]
  (when icon
    (when-let [match (render/match-icon (:name icon) (:size icon) :fill)]
      (let [color (if (= :disabled (state-of object :normal)) :light-gray :silver)
            ix (if (= :right (:placement icon)) (- (+ x width) across (:size icon)) (+ x across))
            iy (js/Math.ceil (+ text-top (/ (- (kit/line-height object) (:size icon)) 2)))]
        (render/icon-gfx match {:x ix :y iy :size (:size icon) :id (:item-id object)
                                :color [nil (theme.model/csscol theme color)]})))))

(defn- render-input [object {:keys [theme]}]
  (let [{:keys [x y width]} (get-in object [:data :rect])
        multiline? (get-in object [:data :multiline])
        px (kit/text-size object)
        [across down] (kit/by-size field-padding object)
        icon (kit/icon-of object input-icon-margin)
        ;; The icon and the space after it are in the padding of its side.
        [pad-l pad-r] (kit/icon-paddings icon across down (kit/line-height object) false)
        pads (+ pad-l pad-r)
        {:keys [laid-out empty?] text-w :width text-h :height}
        (kit/laid-out-text object px (when multiline? (- width pads)))
        empty-w (let [w (if (get-in object [:data :filled])
                          (js/Math.round (* 77 (/ px 18)))
                          (kit/by-size empty-text-width object))]
                  (if (and multiline? (> w (- width pads))) 0 w))
        text-w (if empty? empty-w text-w)
        text-h (if empty? (kit/line-height object) text-h)
        ideal-w (get-in object [:data :ideal-size :width] width)
        ideal-h (get-in object [:data :ideal-size :height] (+ (kit/line-height object) (* 2 down)))
        ;; A one-line input widens to hold its text, a text area keeps its width
        ;; and grows with its text.
        w (if multiline? width (max ideal-w (+ text-w pads)))
        h (if multiline? (max ideal-h (+ text-h (* 2 down))) (+ text-h (* 2 down)))
        rect {:x x :y y :width w :height h}
        text-box {:x (+ x pad-l) :y (+ y (if multiline? down (/ (- h text-h) 2))) :width text-w :height text-h}
        box (if multiline?
              {:x x :y y :width (+ text-w pads) :height (+ (kit/line-height object) (* 2 down))}
              {:x x :y y :width (+ text-w pads) :height h})
        text-col (text-color theme object)]
    (-> object
        (kit/with-block-rects laid-out box text-box)
        (update :data assoc
                :rect rect
                :text-rect box
                :gfx [:g (box-gfx theme object rect)
                      (when multiline? (grip-gfx theme rect))
                      (input-icon object icon theme rect across (:y text-box))
                      (when-not empty?
                        (render/text-gfx laid-out (:y text-box) px (constantly (:x text-box)) text-col))
                      (caret-gfx theme object text-box)]))))

(defmethod render/render-object :w-input [object ctx]
  (kit/labelled object ctx {:index 4} render-input))

(def ^:private chevron-size {:xs 10 :s 12 :m 12 :l0 12 :l1 16 :l2 20})
(def ^:private chevron-gap {:xs 6 :s 8 :m 10 :l0 12 :l1 14 :l2 16})
(def ^:private chevron-room {:xs 14 :s 16 :m 18 :l0 20 :l1 24 :l2 28})

(def ^:private chevron-points
  "The two triangles of the chevron, by size: [t y b c f v] for \"t b t+y c
  t-y c\" and \"t v t+y f t-y f\". Original: mzf (YZm, ZZm scaled by dzf)."
  (let [base-s [6 2 1.5 3.5 7.5 9.5]
        base-l [6 3 0.5 3.5 7.5 10.5]
        scaled (fn [px base] (mapv #(* % (/ px 12)) base))]
    {:xs (scaled 10 base-s) :s base-s :m [5.5 2.5 1 3.5 7.5 10] :l0 base-l
     :l1 (scaled 16 base-l) :l2 (scaled 20 base-l)}))

(def ^:private option-gap
  "The space between a dropdown's boxes, one for each of its options."
  6)

(defn- option-box-gfx
  "The box of a dropdown's second and later options, which has no chevron."
  [theme object {:keys [x y width height]}]
  (let [[bg-tok bg] (kit/color-of theme :wf-element-bg :default)
        [stroke-tok stroke] (kit/color-of theme :wf-subtle-stroke :default)
        radius (kit/by-size field-radius object)]
    [:rect {:x x :y y :width width :height height :rx radius :ry radius :stroke-width 2
            :data-fill bg-tok :data-stroke stroke-tok :fill bg :stroke stroke}]))

(defn- render-dropdown [object {:keys [theme]}]
  (let [{:keys [x y width]} (get-in object [:data :rect])
        px (kit/text-size object)
        [across down] (kit/by-size field-padding object)
        [first-item & more] (kit/block-items object px)
        {:keys [laid-out] text-w :width text-h :height} first-item
        box-w (+ text-w (* 2 across) (kit/by-size chevron-room object))
        ideal-w (get-in object [:data :ideal-size :width] width)
        w (max ideal-w box-w)
        h (+ text-h (* 2 down))
        step (+ h option-gap)
        total-h (+ h (* step (count more)))
        rect {:x x :y y :width w :height total-h}
        first-rect {:x x :y y :width w :height h}
        text-box {:x (+ x across) :y (+ y (/ (- h text-h) 2)) :width text-w :height text-h}
        box {:x x :y y :width box-w :height h}
        options (map-indexed (fn [i item]
                               (let [top (+ y (* step (inc i)))]
                                 (assoc item :y top
                                        :box {:x x :y top :width (+ (:width item) (* 2 across)) :height h}
                                        :text-box {:x (+ x across) :y (+ top (/ (- h (:height item)) 2))
                                                   :width (:width item) :height (:height item)})))
                             more)
        [tok col] (if (= :disabled (state-of object :normal))
                    (kit/color-of theme :wf-disabled-text :default)
                    (kit/color-of theme :wf-text :default))
        r (kit/by-size chevron-size object)
        [t yy b c f v] (kit/by-size chevron-points object)]
    (-> object
        (kit/set-block-rects (into {(:id first-item) [box text-box]}
                                   (map (fn [{:keys [id box text-box]}] [id [box text-box]]))
                                   options))
        (update :data assoc
                :rect rect
                :text-rect (assoc box :width (reduce max (:width box) (map #(get-in % [:box :width]) options)) :height total-h)
                :gfx [:g (box-gfx theme object first-rect)
                      [:svg {:x (- (+ x w) (kit/by-size chevron-gap object) r) :y (+ y (- (/ h 2) (/ r 2))) :width r :height r
                             :viewBox (str "0 0 " r " " r)}
                       [:g {:data-fill tok :data-stroke tok :fill col :stroke col :stroke-linejoin :round :stroke-width 1}
                        [:polygon {:points (str t " " b " " (+ t yy) " " c " " (- t yy) " " c)}]
                        [:polygon {:points (str t " " v " " (+ t yy) " " f " " (- t yy) " " f)}]]]
                      (when (seq options)
                        (into [:g] (map #(option-box-gfx theme object (assoc (:box %) :width w))) options))
                      (kit/text-groups px (cons {:laid-out laid-out :x (:x text-box) :y (:y text-box) :fill [tok col]}
                                                (map (fn [{:keys [laid-out text-box]}]
                                                       {:laid-out laid-out :x (:x text-box) :y (:y text-box) :fill [tok col]})
                                                     options)))]))))

(defmethod render/render-object :w-dropdown [object ctx]
  (kit/labelled object ctx {:index 4} render-dropdown))
