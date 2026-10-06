(ns board.wireframe.element.objects
  "The wireframe components made of a box: rectangles, circles, images,
  avatars and videos (:w-shape), buttons and links (:w-button), tags
  (:w-tag), and text inputs, text areas and dropdowns (:w-input,
  :w-dropdown): their new objects and how they draw. Original: the wireframe
  element catalog $Se (main.js:465895) and the renderers of D3, k_, I3, o_
  and t_ (main.js:505697-506900).
  TODO(port): the icon of images, avatars and videos (it comes from the icon
  index), a component's states (disabled, focused, error) and the sizes and
  icons the context bar offers."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.resize.state :as resize]
            [board.tool.views :as tool-views]
            [board.wireframe.element.kit :as kit]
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

(defmethod render/render-object :w-shape [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        {:keys [deco color] :or {deco :outline color :white}} (get-in object [:data :style])
        ellipse? (= :ellipse (get-in object [:data :shape-type]))
        outline? (not= :fill deco)
        [fill-tok fill] (kit/color-of theme (if outline? :wf-shape-outline-fill :wf-shape-fill) color)
        [stroke-tok stroke] (when outline? (kit/color-of theme :stroke-outline color))
        attrs (cond-> {:data-fill fill-tok :fill fill}
                outline? (assoc :stroke stroke :data-stroke stroke-tok :stroke-width 2))
        shape (if ellipse?
                [:ellipse (assoc attrs :cx (+ x (/ width 2)) :cy (+ y (/ height 2)) :rx (/ width 2) :ry (/ height 2))]
                [:rect (assoc attrs :x x :y y :width width :height height)])]
    (update object :data assoc
            :path (if ellipse?
                    (render/ellipse-path r)
                    (paper/path [[x y] [(+ x width) y] [(+ x width) (+ y height)] [x (+ y height)]] true))
            :gfx [:g shape nil])))

(defn- centered-x
  "Where a line starts to be centered in a box at `x` of width `w`."
  [x w]
  (fn [{:keys [width]}] (+ x (/ (- w width) 2))))

(defmethod render/render-object :w-button [object {:keys [theme]}]
  ;; A button is as wide as its text and 36 more, 40 high; a link is as wide
  ;; as its text and underlined. Original: k_.
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        {:keys [color deco] :or {color :default deco :fill}} (get-in object [:data :style])
        link? (= :underline deco)
        {:keys [laid-out width height]} (kit/laid-out-text object nil)
        ;; Sized to its text, unless it was resized: then as wide as its rect.
        w (if (or (get-in object [:data :autosize]) (nil? rect-w))
            (if link? width (+ width 36))
            (max rect-w (if link? width (+ width 36))))
        h (if link? height 40)
        top (+ y (/ (- h height) 2))
        text-rect {:x (+ x (/ (- w width) 2)) :y top :width width :height height}
        rect {:x x :y y :width w :height h}
        text-col (kit/color-of theme (if link? :text-col :text-auto) color)
        content (render/text-gfx laid-out top kit/font-size (centered-x (:x text-rect) width) text-col)
        [bg-tok bg] (kit/color-of theme :bg color)
        [ul-tok ul] (kit/color-of theme :wf-colored-element-border :default)]
    (-> object
        (kit/with-block-rects laid-out text-rect text-rect)
        (kit/ensure-ideal-width w)
        (update :data assoc
                :rect rect
                :text-rect text-rect
                :gfx (if link?
                       [:g nil [:rect {:x (:x text-rect) :y (+ y h -2) :width width :height 2 :data-fill ul-tok :fill ul}] nil content]
                       [:g nil
                        [:rect {:x (dec x) :y (dec y) :width (+ w 2) :height (+ h 2) :rx 4 :ry 4 :data-fill bg-tok :fill bg}]
                        nil content])))))

(defmethod render/render-object :w-tag [object {:keys [theme]}]
  ;; A tag is as wide as its text and 20 more, 30 high, drawn as a pill.
  ;; Original: I3's renderer.
  (let [{:keys [x y]} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :silver)
        {:keys [laid-out width height]} (kit/laid-out-text object nil)
        w (+ width 20)
        h (+ height 6)
        text-rect {:x (+ x 10) :y (+ y 3) :width width :height height}
        [bg-tok bg] (kit/color-of theme :bg color)
        text-col (kit/color-of theme :text-auto color)]
    (-> object
        (kit/with-block-rects laid-out text-rect text-rect)
        (update :data assoc
                :rect {:x x :y y :width w :height h}
                :text-rect text-rect
                :gfx [:g
                      [:rect {:x (dec x) :y (dec y) :width (+ w 2) :height (+ h 2) :rx (/ (+ h 2) 2) :ry (/ (+ h 2) 2)
                              :data-fill bg-tok :fill bg}]
                      nil
                      (render/text-gfx laid-out (:y text-rect) kit/font-size (centered-x (:x text-rect) width) text-col)]))))

;; A text input: a white box with a border; a text area also has a grip at
;; its corner and grows with its text; a dropdown has a chevron.
;; Original: o_ and t_'s renderers.

(defn- box-gfx [theme {:keys [x y width height]}]
  (let [[bg-tok bg] (kit/color-of theme :wf-element-bg :default)
        [border-tok border] (kit/color-of theme :wf-element-border :default)]
    [:g
     [:rect {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2) :rx 2 :ry 2 :data-fill bg-tok :fill bg}]
     [:rect {:x x :y y :width width :height height :rx 3 :ry 3 :fill :none :stroke-width 2
             :data-stroke border-tok :stroke border}]]))

(defn- grip-gfx [theme {:keys [x y width height]}]
  (let [[tok col] (kit/color-of theme :wf-subtle-stroke :default)
        right (+ x width -7) bottom (+ y height -3)]
    [:g {:data-stroke tok :stroke col :stroke-width 1}
     [:line {:x1 right :x2 (+ right 4) :y1 bottom :y2 (- bottom 4)}]
     [:line {:x1 (- right 4) :x2 (+ right 4) :y1 bottom :y2 (- bottom 8)}]]))

(defmethod render/render-object :w-input [object {:keys [theme]}]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        multiline? (get-in object [:data :multiline])
        {:keys [laid-out empty?] text-w :width text-h :height}
        (kit/laid-out-text object (when multiline? (- width 26)))
        ideal-h (get-in object [:data :ideal-size :height] 40)
        h (if multiline? (max ideal-h (+ text-h 16)) height)
        rect {:x x :y y :width width :height h}
        ;; With no text, the box is 152 wide (and the text 126) and one line high.
        text-box (if empty?
                   {:x (+ x 13) :y (+ y 8) :width 126 :height 24}
                   {:x (+ x 13) :y (+ y (if multiline? 8 (/ (- h text-h) 2))) :width text-w :height text-h})
        box (if empty?
              {:x x :y y :width 152 :height 40}
              {:x x :y y :width (+ text-w 26) :height h})
        ;; Typed text is drawn in the placeholder color, unless the input is
        ;; marked filled.
        text-col (kit/color-of theme (if (get-in object [:data :filled]) :wf-text :wf-placeholder-text) :default)]
    (-> object
        (kit/with-block-rects laid-out box text-box)
        (update :data assoc
                :rect rect
                :text-rect box
                :gfx [:g (box-gfx theme rect)
                      (when multiline? (grip-gfx theme rect))
                      nil
                      (when-not empty?
                        (render/text-gfx laid-out (:y text-box) kit/font-size (constantly (:x text-box)) text-col))
                      nil]))))

(defmethod render/render-object :w-dropdown [object {:keys [theme]}]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        {:keys [laid-out] text-w :width text-h :height} (kit/laid-out-text object nil)
        rect {:x x :y y :width width :height height}
        text-box {:x (+ x 13) :y (+ y (/ (- height text-h) 2)) :width text-w :height text-h}
        box {:x x :y y :width (+ text-w 44) :height height}
        [tok col] (kit/color-of theme :wf-text :default)]
    (-> object
        (kit/with-block-rects laid-out box text-box)
        (update :data assoc
                :rect rect
                :text-rect box
                :gfx [:g (box-gfx theme rect)
                      [:svg {:x (+ x width -22) :y (+ y 14) :width 12 :height 12 :viewBox "0 0 12 12"}
                       [:g {:data-fill tok :data-stroke tok :fill col :stroke col :stroke-linejoin :round :stroke-width 1}
                        [:polygon {:points "5.5 1 8 3.5 3 3.5"}]
                        [:polygon {:points "5.5 10 8 7.5 3 7.5"}]]]
                      nil
                      (render/text-gfx laid-out (:y text-box) kit/font-size (constantly (:x text-box)) [tok col])]))))
