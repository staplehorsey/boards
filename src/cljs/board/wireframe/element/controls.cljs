(ns board.wireframe.element.controls
  "The wireframe components that are controls: checkboxes and radio buttons
  (:w-group), tabs (:w-tabs), switches (:w-toggle), tooltips (:w-tooltip)
  and progress bars, sliders and star ratings (:w-slider). Original: the
  renderers of M3, J3, L3, F3 and H3 (main.js:505979-506930, 468437-468630).
  The stars of a rating are star icons from the icon library."
  (:require [board.movable.state.add :as add]
            [board.movable.views.add :as add-views]
            [board.object.render :as render]
            [board.canvas.pointer.handle :as handle]
            [board.movable.views.selection :as sel]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.text.state :as text]
            [board.undo.state :as undo]
            [items.state]
            [board.viewport.state]
            [uni.flow :as flow :refer [<sub]]
            [board.resize.state :as resize]
            [board.tool.views :as tool-views]
            [board.wireframe.element.kit :as kit]
            [board.wireframe.element.objects :as objects]
            [clojure.string :as str]))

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

(def ^:private group-padding
  "A checkbox's space around its text, [left top right bottom], by size. Original: hii."
  {:xs [18 2 4 2] :s [20 2 4 2] :m [24 4 4 4] :l0 [31 6 4 6] :l1 [36 8 4 8] :l2 [42 10 4 10]})

(def ^:private box-size "Original: jii." {:xs 10 :s 12 :m 16 :l0 20 :l1 24 :l2 28})
(def ^:private box-offset "How far down the box sits. Original: kii." {:xs 5 :s 6 :m 8 :l0 9 :l1 14 :l2 20})
(def ^:private box-radius "A checkbox's corner radius. Original: qii." {:xs 1.5 :s 2 :m 2.5 :l0 3 :l1 3.5 :l2 4})
(def ^:private dot-radius "A radio button's dot. Original: sii." {:xs 2 :s 3 :m 4 :l0 5 :l1 6 :l2 7})

(defn- block-state [object id] (get-in object [:data :content id :state] :normal))

(defn- toggled-state
  "The state a press on an option's box gives it. Original: XQg."
  [state]
  (case state :selected :normal :disabled-selected :disabled :selected))

(defmethod sel/block-hitboxes :w-group [object _vk]
  (let [size (kit/by-size box-size object)
        offset (kit/by-size box-offset object)]
    (for [[id block] (sort-by (comp str :idx val) (get-in object [:data :content]))
          :when (not= :title (:tag block))
          :let [{:keys [x y]} (:rect block)]]
      [id {:rect {:x x :y (+ y offset) :width size :height size}
           :on-click #(flow/dispatch :board.wireframe.element.controls/toggle-item (:item-id object) id)}])))

(flow/reg-event ::toggle-item
                ;; Sets the state of an option: selected, or not. Original: PJg.
                (fn [db object-id block-id]
                  (let [object (items.state/get-item db object-id)
                        state (get-in object [:data :content block-id :state] :normal)
                        ctx (placeholder/render-context db (:parent-id object))]
                    (-> (upd/update-object-f db object-id
                                             #(render/render-object (assoc-in % [:data :content block-id :state] (toggled-state state)) ctx))
                        (undo/reg-checkpoint :operation :undo/set-wireframe-state)))))

(defn- check-points
  "A mark inside a box `size` wide, from points as fractions of it."
  [size points]
  (str/join " " (mapcat (fn [[px py]] [(* size px) (* size py)]) points)))

(defn- item-gfx
  "One option's box: a checkbox or a radio button in its state. Original:
  rii and tii (oii, pii)."
  [theme object id {:keys [x y]} color]
  (let [radio? (= :radio-button (get-in object [:data :group-type]))
        state (block-state object id)
        size (kit/by-size box-size object)
        top (+ y (kit/by-size box-offset object))
        box {:x x :y top :width size :height size}
        checked? (contains? #{:selected :indeterminate} state)
        on? (contains? #{:selected :disabled-selected} state)
        outer (if radio? (/ size 2) (kit/by-size box-radius object))
        inner (dec outer)
        [fill-tok fill] (case state
                          (:selected :indeterminate) (kit/color-of theme :bg color)
                          :disabled (kit/alpha-color-of theme :wf-disabled-element-bg :default 0.4)
                          :disabled-selected (kit/alpha-color-of theme :wf-element-border :default 0.4)
                          (kit/color-of theme :wf-element-bg :white))
        [stroke-tok stroke] (case state
                              (:focused :selected :indeterminate) (kit/color-of theme :bg color)
                              :error (kit/color-of theme :bg :red)
                              (:disabled :disabled-selected) (kit/alpha-color-of theme :wf-element-border :default 0.4)
                              (kit/alpha-color-of theme :wf-element-border :default 0.6))
        [outer-fill-tok outer-fill] (when checked? (kit/color-of theme :bg color))
        [mark-tok mark] (kit/color-of theme (if (= :selected state) :text-auto :wf-disabled-text) color)
        [dash-tok dash] (kit/color-of theme :text-auto color)
        line-attrs {:stroke-width 2 :stroke-linecap :round :stroke-linejoin :round :fill :none}]
    (cond-> [:g {:key (str id)}
             [:rect {:x (inc x) :y (inc top) :width (- size 2) :height (- size 2) :rx inner :ry inner
                     :data-fill fill-tok :fill fill}]
             [:rect (merge {:x x :y top :width size :height size :rx outer :ry outer :stroke-width 2
                            :data-stroke stroke-tok :stroke stroke}
                           (if checked? {:data-fill outer-fill-tok :fill outer-fill} {:fill :none}))]]
      (and radio? on?)
      (conj [:ellipse {:cx (+ x (/ size 2)) :cy (+ top (/ size 2)) :rx (kit/by-size dot-radius object)
                       :ry (kit/by-size dot-radius object)
                       :data-fill mark-tok :fill mark}])
      (not radio?)
      (into [(when on?
               [:svg box [:polyline (merge line-attrs {:points (check-points size [[0.72 0.3] [0.425 0.675] [0.28 0.55]])
                                                       :data-stroke mark-tok :stroke mark})]])
             (when (= :indeterminate state)
               [:svg box [:polyline (merge line-attrs {:points (check-points size [[0.3125 0.5] [0.6875 0.5]])
                                                       :data-stroke dash-tok :stroke dash})]])])
      (and radio? (not on?)) (conj nil))))

(defn- render-group [object {:keys [theme]}]
  ;; Each option is a box and its text, in a row of its own, the box in the
  ;; object's color. Original: M3's renderer (xii, vii).
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        color (get-in object [:data :style :color] :default)
        px (kit/text-size object)
        [pl pt pr pb] (kit/by-size group-padding object)
        items (kit/block-items object px)
        rows (second (reduce (fn [[top out] {:keys [width height] :as item}]
                               (let [row-h (+ height pt pb)]
                                 [(+ top row-h) (conj out (assoc item :y top :row-h row-h :natural (+ width pl pr)))]))
                             [y []] items))
        natural (reduce max 0 (map :natural rows))
        w (if (or (get-in object [:data :autosize]) (nil? rect-w)) natural (max rect-w natural))
        h (reduce + (map :row-h rows))
        rect {:x x :y y :width w :height h}
        ;; The text keeps the box it takes, which the object's :text-rect is,
        ;; however wide the object is.
        fit {:x x :y y :width natural :height h}
        disabled? (fn [id] (contains? #{:disabled :disabled-selected} (block-state object id)))]
    (-> object
        (kit/set-block-rects (into {} (map (fn [{:keys [id y row-h natural width height]}]
                                             [id [{:x x :y y :width natural :height row-h}
                                                  {:x (+ x pl) :y (+ y pt) :width width :height height}]]))
                                   rows))
        (kit/ensure-ideal-width w)
        (update :data assoc
                :rect rect :text-rect fit
                :gfx [:g (into [:g] (map #(item-gfx theme object (:id %) {:x x :y (:y %)} color)) rows)
                      (kit/text-groups px (map (fn [{:keys [id laid-out y]}]
                                                 {:laid-out laid-out :x (+ x pl) :y (+ y pt)
                                                  :fill (kit/color-of theme (if (disabled? id) :wf-disabled-text :text) color)})
                                               rows))]))))

(defmethod render/render-object :w-group [object ctx]
  (kit/labelled object ctx {:index 2} render-group))

(def ^:private tab-padding
  "A tab's space left and right of its text and above and below it, by size.
  Original: Tji (Uji)."
  {:xs 6 :s 8 :m 10 :l0 10 :l1 12 :l2 14})

(def ^:private vertical-tab-left
  "The room a vertical tab keeps for its bar and icon, by size. Original: Rji."
  {:xs 12 :s 15 :m 15 :l0 15 :l1 21 :l2 27})

(def ^:private tab-icon-size-top
  "A tab's icon size when the icons are over the text (mobile tabs), by size. Original: Mji."
  {:xs 20 :s 24 :m 24 :l0 24 :l1 32 :l2 40})

(def ^:private tab-icon-gap-top
  "The space between a tab's icon and the text under it, by size. Original: Pji."
  {:xs 4 :s 5 :m 5 :l0 5 :l1 7 :l2 9})

(def ^:private tab-icon-gap-horizontal
  "The space between a tab's icon and its text in a row of tabs, by size. Original: Qji."
  {:xs 6 :s 8 :m 8 :l0 10 :l1 14 :l2 18})

(defn- tab-state [object id]
  (get-in object [:data :content id :state] :normal))

(defmethod render/render-object :w-tabs [object {:keys [theme]}]
  ;; A tab is its text with padding around it, the selected one marked by a
  ;; bar under it; vertical tabs have the bar at their left, mobile tabs a
  ;; smaller text under an icon. A tab can have an icon at the left or right
  ;; of its text, or over it. Tabs lie side by side, or one under another.
  ;; Original: J3's renderer (gki, eki, cki, $ji).
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        direction (get-in object [:data :direction] :horizontal)
        vertical? (= :vertical direction)
        mobile? (= :top (get-in object [:data :icon-placement]))
        ;; A vertical row of tabs has its icons at a side.
        placement (let [p (get-in object [:data :icon-placement] :left)] (if (and vertical? (= :top p)) :left p))
        color (get-in object [:data :style :color] :default)
        px (kit/text-size object)
        pad (kit/by-size tab-padding object)
        items (mapv (fn [item] (assoc item :icon-name (get-in object [:data :content (:id item) :icon-name])))
                    (kit/block-items object px))
        any-icon? (boolean (some :icon-name items))
        ;; Icons over the text only when the tabs have some.
        icons-top? (and mobile? any-icon?)
        icon-size (if icons-top? (kit/by-size tab-icon-size-top object) (kit/by-size kit/icon-sizes object))
        icon-gap (cond icons-top? (kit/by-size tab-icon-gap-top object)
                       vertical? (kit/by-size vertical-tab-left object)
                       :else (kit/by-size tab-icon-gap-horizontal object))
        icon-room? (fn [{:keys [icon-name]}] (if vertical? any-icon? (or icons-top? (some? icon-name))))
        left-base (if vertical?
                    (+ 4 (if (#{:top :left} placement) (kit/by-size vertical-tab-left object) pad))
                    pad)
        right-base (if (and vertical? (#{:top :right} placement)) (kit/by-size vertical-tab-left object) pad)
        paddings (fn [item]
                   (let [room (if (icon-room? item) (+ icon-size icon-gap) 0)]
                     [(+ left-base (if (= :left placement) room 0)) (+ right-base (if (= :right placement) room 0))]))
        text-h (reduce max 0 (map :height items))
        natural-of (fn [{:keys [width] :as item}]
                     (if mobile? (+ width 17) (let [[l r] (paddings item)] (+ width l r))))
        h (cond mobile? 58 vertical? (+ pad text-h pad) :else (+ pad text-h 4 pad))
        autosize? (or (get-in object [:data :autosize]) (nil? rect-w))
        naturals (mapv natural-of items)
        ;; A wider object than its tabs gives the difference to the last (or, one
        ;; under another, to each).
        extra (if autosize? 0 (max 0 (- rect-w (if vertical? (reduce max 0 naturals) (reduce + naturals)))))
        widths (cond vertical? (mapv #(+ % (if autosize? 0 (max 0 (- rect-w (reduce max 0 naturals))))) naturals)
                     :else (update naturals (dec (count naturals)) + extra))
        tabs (second (reduce (fn [[at out] [item w]]
                               (let [tab (assoc item :w w :x (if vertical? x at) :y (if vertical? at y))]
                                 [(+ at (if vertical? h w)) (conj out tab)]))
                             [(if vertical? y x) []] (map vector items widths)))
        w (if vertical? (reduce max 0 widths) (reduce + widths))
        total-h (if vertical? (* h (count items)) h)
        rect {:x x :y y :width w :height total-h}
        state-of-tab (fn [{:keys [id]}] (tab-state object id))
        [tok col] (kit/color-of theme :text-col color)
        bar-of (fn [{:keys [x y w]}]
                 (cond vertical? {:x x :y y :width 4 :height h}
                       mobile? {:x (+ x 8) :y (+ y 54) :width (- w 16) :height 4}
                       :else {:x (+ x pad) :y (+ y (- h 4)) :width (- w (* 2 pad)) :height 4}))
        ;; The text is centered between the paddings, which leave room for the icon.
        text-x (fn [{:keys [x w width] :as tab}]
                 (let [[l r] (paddings tab)]
                   (cond vertical? (+ x l)
                         mobile? (+ x (/ (- w width) 2))
                         :else (+ x l (/ (- w l r width) 2)))))
        text-y (fn [{:keys [y]}] (+ y (if mobile? 29 pad)))
        icon-of (fn [{:keys [icon-name width height] :as tab}]
                  (when (and icon-name (render/match-icon icon-name icon-size :fill))
                    (let [match (render/match-icon icon-name icon-size :fill)
                          [ix iy] (cond icons-top? [(+ (:x tab) (/ (- (:w tab) icon-size) 2)) (:y tab)]
                                        (= :right placement) [(+ (text-x tab) width icon-gap) (+ (text-y tab) (/ (- height icon-size) 2))]
                                        :else [(- (text-x tab) icon-gap icon-size) (+ (text-y tab) (/ (- height icon-size) 2))])
                          disabled? (= :disabled (state-of-tab tab))]
                      (render/icon-gfx match {:x ix :y iy :size icon-size :id (str (:item-id object) "-" (:id tab))
                                              :color (if disabled?
                                                       (kit/color-of theme :wf-disabled-text :default)
                                                       [tok col])}))))
        n (count items)]
    (-> object
        (kit/set-block-rects (into {} (map (fn [{:keys [id x y w width height] :as tab}]
                                             [id [{:x x :y y :width w :height h}
                                                  {:x (text-x tab) :y (text-y tab) :width width :height height}]]))
                                   tabs))
        (cond-> (not vertical?) (kit/ensure-ideal-width w))
        (update :data assoc
                :cols (if vertical? 1 n) :rows (if vertical? n 1)
                :rect rect :text-rect rect
                :gfx [:g (into [:g]
                               (map (fn [tab]
                                      [:g {:data-fill tok :fill col}
                                       (when (= :selected (state-of-tab tab)) [:rect (bar-of tab)]) (icon-of tab)]))
                               tabs)
                      (kit/text-groups px (map (fn [{:keys [laid-out] :as tab}]
                                                 {:laid-out laid-out :x (text-x tab) :y (text-y tab)
                                                  :fill (case (state-of-tab tab)
                                                          :disabled (kit/color-of theme :wf-disabled-text :white)
                                                          :selected [tok col]
                                                          (kit/color-of theme :text :white))})
                                               tabs))]))))

(def ^:private tooltip-padding
  "A tooltip's space around its text, [across down], by size. Original: Jgn."
  {:xs [6 4] :s [12 6] :m [18 8] :l0 [24 10] :l1 [30 12] :l2 [36 14]})

(def ^:private arrow-length "How far the arrow reaches out. Original: Xki." {:xs 4 :s 6 :m 8 :l0 10 :l1 12 :l2 14})
(def ^:private tooltip-radius "Original: $ki." {:xs 2 :s 3 :m 3 :l0 3 :l1 4 :l2 5})

(defn- arrow-base
  "Where a tooltip's arrow starts on its edge: `along` its length, kept `2k`
  from the corners. Original: Zki."
  [{:keys [x y width height]} placement k arrow-dist]
  (let [vertical-side? (contains? #{:top :bottom} placement)
        along (min (max (* 2 k) arrow-dist) (- (if vertical-side? width height) (* 2 k)))]
    (case placement
      :top [(+ x along) y]
      :bottom [(+ x along) (+ y height)]
      :left [x (+ y along)]
      :right [(+ x width) (+ y along)])))

(defn- arrow-points
  "The arrow's points for `placement`, `k` long. Original: Wki."
  [placement k]
  (case placement
    :top (str "0 " k " " k " 0 " (* 2 k) " " k)
    :right (str "0 0 " k " " k " 0 " (* 2 k))
    :bottom (str "0 0 " (* 2 k) " 0 " k " " k)
    :left (str "0 " k " " k " 0 " k " " (* 2 k))))

(defmethod render/render-object :w-tooltip [object {:keys [theme]}]
  ;; A rounded box with an arrow out of one side, near its start. Original:
  ;; F3's renderer (ali, Zki).
  (let [{:keys [x y] rect-w :width} (get-in object [:data :rect])
        placement (get-in object [:data :arrow-placement] :bottom)
        arrow-dist (get-in object [:data :arrow-dist] 16)
        px (kit/text-size object)
        k (kit/by-size arrow-length object)
        [across down] (kit/by-size tooltip-padding object)
        pad-left (+ across (if (= :left placement) k 0)) pad-right (+ across (if (= :right placement) k 0))
        pad-top (+ down (if (= :top placement) k 0)) pad-bottom (+ down (if (= :bottom placement) k 0))
        {:keys [laid-out] text-w :width text-h :height} (kit/laid-out-text object px nil)
        natural (+ text-w pad-left pad-right)
        w (if (or (get-in object [:data :autosize]) (nil? rect-w)) natural (max rect-w natural))
        h (+ text-h pad-top pad-bottom)
        rect {:x x :y y :width w :height h}
        text-box {:x (+ x pad-left) :y (+ y pad-top) :width text-w :height text-h}
        ;; The box is the rect less the side the arrow is on.
        body (case placement
               :top {:x x :y (+ y k) :width w :height (- h k)}
               :bottom {:x x :y y :width w :height (- h k)}
               :left {:x (+ x k) :y y :width (- w k) :height h}
               :right {:x x :y y :width (- w k) :height h})
        [ax ay] (arrow-base rect placement k arrow-dist)
        [tx ty] (case placement
                  :top [(- ax k 1) ay]
                  (:right :bottom) [(- ax k 1) (- ay k 1)]
                  :left [ax (- ay k 1)])
        [bg-tok bg] (kit/color-of theme :bg :default)
        radius (kit/by-size tooltip-radius object)]
    (-> object
        (kit/with-block-rects laid-out text-box text-box)
        (update :data assoc
                :rect rect :text-rect text-box
                :gfx [:g [:g {:data-fill bg-tok :fill bg}
                          [:rect (assoc body :rx radius :ry radius)]
                          [:polyline {:points (arrow-points placement (inc k)) :transform (str "translate(" tx " " ty ")")}]]
                      (render/text-gfx laid-out (:y text-box) px (constantly (:x text-box))
                                       (kit/color-of theme :text-auto :default))]))))

(def ^:private toggle-size
  "A switch's width and height by size. Original: Hgn."
  {:xs [32 20] :s [40 24] :m [48 28] :l0 [56 32] :l1 [64 36] :l2 [72 40]})

(defmethod render/render-object :w-toggle [object {:keys [theme]}]
  (let [{:keys [x y]} (get-in object [:data :rect])
        [w h] (kit/by-size toggle-size object)
        state (get-in object [:data :state] :selected)
        on? (contains? #{:selected :disabled-selected} state)
        disabled? (contains? #{:disabled :disabled-selected} state)
        color (get-in object [:data :style :color] :default)
        r (/ h 2)
        [bg-tok bg] (if (contains? #{:unselected :disabled} state)
                      (kit/color-of theme :wf-toggle-off-bg color)
                      (kit/color-of theme :bg color))
        [back-tok back] (kit/color-of theme :wf-element-bg color)
        [tr-tok tr] (kit/color-of theme (if on? :wf-toggle-tracker-bg :wf-toggle-off-tracker-bg) :default)
        box {:x x :y y :width w :height h}]
    (update object :data assoc
            :rect box
            :gfx [:g
                  (when disabled? [:rect (assoc box :rx r :ry r :data-fill back-tok :fill back)])
                  [:rect (assoc box :rx r :ry r :fill-opacity (if disabled? 0.5 1) :data-fill bg-tok :fill bg)]
                  [:ellipse {:cx (if on? (- (+ x w) r) (+ x r)) :cy (+ y r) :rx (- r 3) :ry (- r 3)
                             :fill-opacity (if disabled? 0.4 1) :data-fill tr-tok :fill tr}]])))

(defn- num [n]
  (let [r (/ (js/Math.round (* n 100000)) 100000)]
    (str r)))

(defn- progress-path
  "The filled left part of a progress bar `pw` wide and `h` high from
  (x, y), rounded at its left end by `r`: paper.js's path data."
  [x y pw h r]
  (let [s (- pw r)
        k (* r 0.5522847498)
        m (- r k)]
    (str "M" (num (+ x pw)) "," (num (+ y h))
         "c" (num (- (/ s 2))) ",0 " (num (- s)) ",0 " (num (- s)) ",0"
         "c" (num (- k)) ",0 " (num (- r)) "," (num (- m)) " " (num (- r)) "," (num (- r))
         "v" (num (- (* 2 r) h))
         "c0," (num (- k)) " " (num m) "," (num (- r)) " " (num r) "," (num (- r))
         "c0,0 " (num (/ s 2)) ",0 " (num s) ",0")))

(def ^:private knob-size "A slider's knob. Original: sji." {:xs 12 :s 15 :m 18 :l0 21 :l1 24 :l2 27})
(def ^:private track-thickness "Original: tgn." {:xs 2 :s 3 :m 6 :l0 9 :l1 12 :l2 15})
(def ^:private track-radius "Original: sgn." {:xs 1 :s 2 :m 3 :l0 3 :l1 4 :l2 5})
(def ^:private progress-height "Original: ugn." {:xs 3 :s 6 :m 16 :l0 32 :l1 48 :l2 64})
(def ^:private star-size "Original: oji." {:xs 12 :s 14 :m 16 :l0 18 :l1 24 :l2 32})
(def ^:private star-gap "Original: pji." {:xs 2 :s 3 :m 4 :l0 6 :l1 8 :l2 10})

(def ^:private slider-label-gap "Original: Aji." {:xs 0 :s 1 :m 2 :l0 3 :l1 4 :l2 5})

(defn- render-slider [object {:keys [theme]}]
  (let [{:keys [x y width]} (get-in object [:data :rect])
        {:keys [slider-type pos color] :or {pos 0.5}} (merge (:data object) (get-in object [:data :style]))
        color (or color :default)
        [bg-tok bg] (kit/color-of theme :wf-slider-bg color)
        [fg-tok fg] (kit/color-of theme :wf-slider-fg color)
        radius (kit/by-size track-radius object)
        pw (js/Math.round (* pos width))]
    (case slider-type
      :progress
      (let [h (kit/by-size progress-height object)]
        (update object :data assoc
                :rect {:x x :y y :width width :height h}
                :gfx [:g [:g
                          [:rect {:x x :y y :width width :height h :rx radius :ry radius :data-fill bg-tok :fill bg}]
                          [:path {:d (progress-path x y pw h radius) :data-fill fg-tok :fill fg}]]
                      nil]))
      :slider
      (let [knob (kit/by-size knob-size object)
            r (/ knob 2)
            track (kit/by-size track-thickness object)
            top (+ y (/ (- knob track) 2))
            cx (min (max (+ x pw) (+ x r)) (- (+ x width) r))]
        (update object :data assoc
                :rect {:x x :y y :width width :height knob}
                :gfx [:g [:g
                          [:rect {:x x :y top :width width :height track :rx radius :ry radius :data-fill bg-tok :fill bg}]
                          [:rect {:x x :y top :width pw :height track :rx radius :ry radius :data-fill fg-tok :fill fg}]
                          [:ellipse {:cx cx :cy (+ y r) :rx r :ry r :data-fill fg-tok :fill fg}]]
                      nil]))
      ;; Five star icons, the first (pos * 5) in the slider's color and the rest in its
      ;; track color. Nothing is drawn until the icon library has loaded.
      ;; Original: render-slider on :stars (uji) with QZ.
      (let [size (kit/by-size star-size object)
            step (+ size (kit/by-size star-gap object))
            w (+ (* 5 size) (* 4 (kit/by-size star-gap object)))
            filled (js/Math.floor (* pos 5))
            match (render/match-icon "shape-star" size :fill)]
        (update object :data assoc :rect {:x x :y y :width w :height size}
                :gfx [:g (when match
                           (into [:g]
                                 (map (fn [i]
                                        (render/icon-gfx match {:x (+ x (* i step)) :y y :size size
                                                                :id (str (:item-id object) "-" i)
                                                                :color (if (< i filled) [fg-tok fg] [bg-tok bg])})))
                                 (range 5)))
                      nil])))))

(defmethod render/render-object :w-slider [object ctx]
  (kit/labelled object ctx {:index 2 :bold-word? true :label-text-rect? true
                            :gap (when (= :slider (get-in object [:data :slider-type]))
                                   (kit/by-size slider-label-gap object))}
                render-slider))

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

;; A tooltip's sizes stop below the largest.
(defmethod text/supported-text-sizes :w-tooltip [_] [:xs :s :m :l0 :l1])

;; ---------------------------------------------------------------------------
;; Handles

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db :board.viewport.state/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)}))

(defn- nearest-edge
  "The side of `rect` nearest `pos`, and how far along it the nearest point
  is."
  [{:keys [x y width height]} {px :x py :y}]
  (let [inside (fn [lo size p] (max lo (min p (+ lo size))))
        candidates [[:top (js/Math.abs (- py y)) (- (inside x width px) x)]
                    [:bottom (js/Math.abs (- py (+ y height))) (- (inside x width px) x)]
                    [:left (js/Math.abs (- px x)) (- (inside y height py) y)]
                    [:right (js/Math.abs (- px (+ x width))) (- (inside y height py) y)]]
        [side _ along] (apply min-key second candidates)]
    [side along]))

(defn- move-tip
  "The tooltip's arrow on the edge nearest `pos`. Original: jli."
  [db id pos]
  (let [object (items.state/get-item db id)
        [side along] (nearest-edge (get-in object [:data :rect]) pos)
        ctx (placeholder/render-context db (:parent-id object))]
    (upd/update-object-f db id
                         #(render/render-object (update % :data assoc :arrow-placement side :arrow-dist (js/Math.round along)) ctx))))

(defmethod sel/extra-handles :w-tooltip [object vk]
  (let [zoom (<sub :board.viewport.state/zoom vk)
        rect (get-in object [:data :rect])
        placement (get-in object [:data :arrow-placement] :bottom)
        k (kit/by-size arrow-length object)
        [ax ay] (arrow-base rect placement k (get-in object [:data :arrow-dist] 16))
        d (* zoom 12)
        [hx hy] (case placement :top [ax (- ay d)] :bottom [ax (+ ay d)] :left [(- ax d) ay] :right [(+ ax d) ay])
        id (:item-id object)]
    [sel/round-handle {:x hx :y hy :zoom zoom :data-wc "tooltip-tip-handle"
                       :on-mouse-down (fn [^js e]
                                        (when (zero? (.-button e))
                                          (.stopPropagation e)
                                          (handle/start! vk e {:start [(fn [db] db)]
                                                               :move (fn [^js ev] [move-tip id (board-pos vk ev)])
                                                               :finish [(fn [db] (undo/reg-checkpoint db :operation :undo/set-arrow))]
                                                               :cancel [(fn [db] db)]})))}]))

(defn- set-value
  "A slider's value as far along its track as `pos` is. Original: Dji."
  [db id pos]
  (let [object (items.state/get-item db id)
        {:keys [x width]} (get-in object [:data :rect])
        value (max 0 (min 1 (/ (- (:x pos) x) width)))
        ctx (placeholder/render-context db (:parent-id object))]
    (upd/update-object-f db id #(render/render-object (assoc-in % [:data :pos] value) ctx))))

(defmethod sel/extra-handles :w-slider [object vk]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        slider-type (get-in object [:data :slider-type])
        zoom (<sub :board.viewport.state/zoom vk)
        pos (get-in object [:data :pos] 0.5)
        knob (kit/by-size knob-size object)
        room (kit/label-room object (when (= :slider slider-type) (kit/by-size slider-label-gap object)))
        top (+ y room)
        center (js/Math.round (* pos width))
        id (:item-id object)
        start (fn [^js e]
                (when (zero? (.-button e))
                  (.stopPropagation e)
                  (handle/start! vk e {:start [(fn [db] db)]
                                       :move (fn [^js ev] [set-value id (board-pos vk ev)])
                                       :finish [(fn [db] (undo/reg-checkpoint db :operation :undo/set-slider))]
                                       :cancel [(fn [db] db)]})))]
    (if (= :slider slider-type)
      (let [cx (min (max (+ x center) (+ x (/ knob 2))) (- (+ x width) (/ knob 2)))]
        [:g {:data-wc "slider-value-handle" :on-mouse-down start :cursor "ew-resize"}
         [:rect {:x (- cx (/ knob 2)) :y top :width knob :height knob :fill-opacity 0}]])
      [sel/round-handle {:x (+ x center) :y (+ y height (* zoom 12)) :zoom zoom :data-wc "slider-value-handle"
                         :on-mouse-down start}])))
