(ns board.wireframe.element.controls
  "The wireframe components that are controls: checkboxes and radio buttons
  (:w-group), tabs (:w-tabs), switches (:w-toggle), tooltips (:w-tooltip)
  and progress bars, sliders and star ratings (:w-slider). Original: the
  renderers of M3, J3, L3, F3 and H3 (main.js:505979-506930, 468437-468630).
  TODO(port): a component's states (disabled, focused), tabs with several
  tabs and an icon, a tooltip's other arrow placements, and the sliders'
  dragging."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.resize.state :as resize]
            [board.tool.views :as tool-views]
            [board.wireframe.element.kit :as kit]
            [board.wireframe.element.objects :as objects]))

;; ---------------------------------------------------------------------------
;; New objects

(defmethod add/new-object-data :w-group [{:keys [element]} _]
  (let [checkbox? (= :checkbox element)]
    (cond-> {:object-type :w-group :group-type element :autosize true
             :content (objects/text-block element (if checkbox? "Checkbox" "Radio Button"))
             :size :m :style {:color :default} :hitboxes nil :ref-item-deps nil
             :rect {:width (if checkbox? 102 127) :height 32} :v 91}
      (not checkbox?) (assoc :blocks nil))))

(defn- tab-content [element icon-name]
  (let [[id block] (first (objects/text-block element "Tab"))]
    {id (assoc block :icon-name icon-name :state :selected)}))

(defmethod add/new-object-data :w-tabs [{:keys [element]} _]
  (let [mobile? (= :h-mobile-tabs element)
        vertical? (= :v-tabs element)]
    (cond-> {:object-type :w-tabs :autosize true :cols 1 :rows 1 :direction (if vertical? :vertical :horizontal)
             :content (tab-content element (when mobile? "mug")) :size (if mobile? :s :m) :style {:color :default}
             :hitboxes nil :ref-item-deps nil :rect (cond vertical? {:width 56 :height 44}
                                                          mobile? {:width 40 :height 58}
                                                          :else {:width 47 :height 48})
             :v 91}
      (not vertical?) (assoc :icon-placement (if mobile? :top :left)))))

(defmethod add/new-object-data :w-tooltip [{:keys [element]} _]
  {:object-type :w-tooltip :autosize true :arrow-dist 16 :arrow-placement :bottom :size :s
   :content (objects/text-block element "Tooltip") :hitboxes nil :ref-item-deps nil
   :rect {:width 68 :height 38} :v 91})

(defmethod add/new-object-data :w-toggle [_ _]
  {:object-type :w-toggle :size :m :state :selected :style {:color :default} :rect {:width 48 :height 28} :v 91})

(defmethod add/new-object-data :w-slider [{:keys [element]} _]
  (let [[slider-type pos rect ideal] (case element
                                       :progress-bar [:progress 0.5 {:width 192 :height 16} {:width 192}]
                                       :slider [:slider 0.5 {:width 192 :height 18} {:width 192}]
                                       :stars [:stars 0.8 {:width 96 :height 16} nil])]
    (cond-> {:object-type :w-slider :slider-type slider-type :pos pos :size :m :style {:color :default}
             :text-rect nil :rect rect :v 91}
      ideal (assoc :ideal-size ideal))))

;; Typed into on being placed. Original: v3.
(doseq [t [:w-group :w-tabs :w-tooltip]]
  (defmethod add-views/edit-on-add? t [_] true))

(doseq [t [:w-group :w-tabs :w-tooltip :w-toggle :w-slider]]
  (defmethod tool-views/tool-mouse-move t [db _ vk info] (add-views/update-placeholder-pos db vk info))
  (defmethod tool-views/tool-mouse-leave t [db _ _ _] (add-views/preadd-leave-canvas db))
  (defmethod tool-views/tool-mouse-down t [_ vk e] (add-views/start-placement! vk e)))

;; ---------------------------------------------------------------------------
;; Drawing

(defn- first-block-id [object]
  (some-> (get-in object [:data :content]) (->> (sort-by (comp str :idx val)) ffirst) str))

(defmethod render/render-object :w-group [object {:keys [theme]}]
  ;; A 16px box (round for a radio button) and the text 24px on; 32 high.
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        radio? (= :radio-button (get-in object [:data :group-type]))
        color (get-in object [:data :style :color] :default)
        {:keys [laid-out] text-w :width text-h :height} (kit/laid-out-text object nil)
        natural (+ text-w 28)
        w (if (or (get-in object [:data :autosize]) (nil? rect-w)) natural (max rect-w 28))
        rect {:x x :y y :width w :height 32}
        ;; The text keeps the box it takes, which the object's :text-rect and
        ;; its block's :rect are, however wide the object is.
        fit {:x x :y y :width natural :height 32}
        text-box {:x (+ x 24) :y (+ y 4) :width text-w :height text-h}
        [bg-tok bg] (kit/color-of theme :wf-element-bg :white)
        [border-tok border] (kit/alpha-color-of theme :wf-element-border color 0.6)
        r (if radio? 7 1.5)
        key (first-block-id object)
        box [:g {:key key}
             [:rect {:x (inc x) :y (+ y 9) :width 14 :height 14 :rx r :ry r :data-fill bg-tok :fill bg}]
             [:rect {:x x :y (+ y 8) :width 16 :height 16 :rx (+ r 1) :ry (+ r 1) :fill :none :stroke-width 2
                     :data-stroke border-tok :stroke border}]
             nil]]
    (-> object
        (kit/with-block-rects laid-out fit text-box)
        (kit/ensure-ideal-width w)
        (update :data assoc
                :rect rect :text-rect fit
                :gfx [:g [:g (if radio? box (conj box nil))]
                      (render/text-gfx laid-out (:y text-box) kit/font-size (constantly (:x text-box))
                                       (kit/color-of theme :text color))]))))

(defmethod render/render-object :w-tabs [object {:keys [theme]}]
  ;; A tab is its text with 10px around it, 48 high, the selected one marked
  ;; by a bar under it; vertical tabs have the bar at their left, mobile
  ;; tabs a smaller text over an icon.
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        {:keys [direction size] :or {direction :horizontal size :m}} (:data object)
        vertical? (= :vertical direction)
        mobile? (= :s size)
        color (get-in object [:data :style :color] :default)
        font-size (if mobile? 15 kit/font-size)
        {:keys [laid-out] text-w :width text-h :height} (kit/laid-out-text object font-size nil)
        natural (cond vertical? (+ text-w 29) mobile? (+ text-w 17) :else (+ text-w 20))
        w (if (or (get-in object [:data :autosize]) (nil? rect-w)) natural (max rect-w natural))
        h (cond vertical? 44 mobile? 58 :else 48)
        rect {:x x :y y :width w :height h}
        text-box {:x (cond vertical? (+ x 19) :else (+ x (/ (- w text-w) 2)))
                  :y (+ y (if mobile? 29 10)) :width text-w :height text-h}
        bar (cond vertical? {:x x :y y :width 4 :height h}
                  mobile? {:x (+ x 8) :y (+ y 54) :width (- w 16) :height 4}
                  :else {:x (+ x 10) :y (+ y 44) :width (- w 20) :height 4})
        [tok col] (kit/color-of theme :text-col color)]
    (-> object
        (kit/with-block-rects laid-out rect text-box)
        (cond-> (not vertical?) (kit/ensure-ideal-width w))
        (update :data assoc
                :rect rect :text-rect rect
                :gfx [:g [:g [:g {:data-fill tok :fill col} [:rect bar] nil]]
                      (render/text-gfx laid-out (:y text-box) font-size (constantly (:x text-box)) [tok col])]))))

(defmethod render/render-object :w-tooltip [object {:keys [theme]}]
  ;; A rounded box with an arrow down from near its left; the text is 15px.
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        font-size 15
        arrow-dist (get-in object [:data :arrow-dist] 16)
        {:keys [laid-out] text-w :width text-h :height} (kit/laid-out-text object font-size nil)
        w (if (or (get-in object [:data :autosize]) (nil? rect-w)) (+ text-w 24) (max rect-w 24))
        rect {:x x :y y :width w :height 38}
        text-box {:x (+ x 12) :y (+ y 6) :width text-w :height text-h}
        [bg-tok bg] (kit/color-of theme :bg :default)]
    (-> object
        (kit/with-block-rects laid-out text-box text-box)
        (update :data assoc
                :rect rect :text-rect text-box
                :gfx [:g [:g {:data-fill bg-tok :fill bg}
                          [:rect {:x x :y y :width w :height 32 :rx 3 :ry 3}]
                          [:polyline {:points "0 0 14 0 7 7" :transform (str "translate(" (+ x arrow-dist -7) " " (+ y 31) ")")}]]
                      (render/text-gfx laid-out (:y text-box) font-size (constantly (:x text-box))
                                       (kit/color-of theme :text-auto :default))]))))

(defmethod render/render-object :w-toggle [object {:keys [theme]}]
  (let [{:keys [x y]} (get-in object [:data :rect])
        on? (= :selected (get-in object [:data :state]))
        color (get-in object [:data :style :color] :default)
        [bg-tok bg] (if on? (kit/color-of theme :bg color) (kit/color-of theme :wf-toggle-off-bg :default))
        [tr-tok tr] (kit/color-of theme (if on? :wf-toggle-tracker-bg :wf-toggle-off-tracker-bg) :default)]
    (update object :data assoc
            :rect {:x x :y y :width 48 :height 28}
            :gfx [:g nil
                  [:rect {:x x :y y :width 48 :height 28 :rx 14 :ry 14 :fill-opacity 1 :data-fill bg-tok :fill bg}]
                  [:ellipse {:cx (+ x (if on? 34 14)) :cy (+ y 14) :rx 11 :ry 11 :fill-opacity 1 :data-fill tr-tok :fill tr}]])))

(defn- num [n]
  (let [r (/ (js/Math.round (* n 100000)) 100000)]
    (str r)))

(defn- progress-path
  "The filled left part of a progress bar `pw` wide and `h` high from
  (x, y), rounded at its left end: paper.js's path data."
  [x y pw h]
  (let [s (- pw 3)]
    (str "M" (num (+ x pw)) "," (num (+ y h))
         "c" (num (- (/ s 2))) ",0 " (num (- s)) ",0 " (num (- s)) ",0"
         "c-1.65685,0 -3,-1.34315 -3,-3"
         "v" (num (- 6 h))
         "c0,-1.65685 1.34315,-3 3,-3"
         "c0,0 " (num (/ s 2)) ",0 " (num s) ",0")))

(defmethod render/render-object :w-slider [object {:keys [theme]}]
  (let [{:keys [x y width]} (get-in object [:data :rect])
        {:keys [slider-type pos color] :or {pos 0.5}} (merge (:data object) (get-in object [:data :style]))
        color (or color :default)
        [bg-tok bg] (kit/color-of theme :wf-slider-bg color)
        [fg-tok fg] (kit/color-of theme :wf-slider-fg color)
        pw (* pos width)]
    (case slider-type
      :progress
      (update object :data assoc
              :rect {:x x :y y :width width :height 16}
              :gfx [:g [:g
                        [:rect {:x x :y y :width width :height 16 :rx 3 :ry 3 :data-fill bg-tok :fill bg}]
                        [:path {:d (progress-path x y pw 16) :data-fill fg-tok :fill fg}]]
                    nil])
      :slider
      (update object :data assoc
              :rect {:x x :y y :width width :height 18}
              :gfx [:g [:g
                        [:rect {:x x :y (+ y 6) :width width :height 6 :rx 3 :ry 3 :data-fill bg-tok :fill bg}]
                        [:rect {:x x :y (+ y 6) :width pw :height 6 :rx 3 :ry 3 :data-fill fg-tok :fill fg}]
                        [:ellipse {:cx (+ x pw) :cy (+ y 9) :rx 9 :ry 9 :data-fill fg-tok :fill fg}]]
                    nil])
      ;; TODO(port): the stars; they are drawn outside the stored gfx.
      (update object :data assoc :rect {:x x :y y :width 96 :height 16} :gfx [:g nil nil]))))

;; Resized, they keep the width they were given and are no longer sized to
;; their text. Original: the resize rules of W9e.
(defn- resized-width [object]
  (-> object
      (update :data dissoc :autosize)
      (assoc-in [:data :ideal-size :width] (get-in object [:data :rect :width]))))

(defmethod resize/on-resize :w-group [object] (resized-width object))
(defmethod resize/on-resize :w-tabs [object] (resized-width object))
(defmethod resize/on-resize :w-tooltip [object] (update object :data dissoc :autosize))
(defmethod resize/on-resize :w-slider [object]
  (assoc-in object [:data :ideal-size :width] (get-in object [:data :rect :width])))
