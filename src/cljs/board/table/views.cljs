(ns board.table.views
  "What a selected table shows over the canvas: a thin outline round it or
  its selected cells, and once cells are selected the grips along its top and
  left (to select columns and rows) and the plus strips at its right and
  bottom (to add a column or row). Original: the table's selection outline
  (data-wc \"table-selection-outline\") and its grip bars, which the original
  draws with its table's DOM (common.table.*).
  TODO(port): dragging the grips to move columns and rows, resizing columns
  from the lines between them, and the hover state of the strips."
  (:require [board.contextbar.state.frame :as frame]
            [board.selection.views :as selection-views]
            [board.table.ops]
            [board.table.select :as select]
            [board.table.state]
            [board.viewport.state :as viewport]
            [uni.flow :as flow :refer [<sub]]))

(def ^:private purple "var(--us-fg-accent-purple-4f1c4388)")

(defn- outline
  "The outline of `rect` (a cell range), a pixel and a half wide two pixels
  outside it, over a tint of the selection color."
  [{:keys [x y width height]}]
  (let [w 1.5
        x (- x 2) y (- y 2) width (+ width 4) height (+ height 4)]
    [:g {:data-wc "table-selection-outline"}
     [:rect {:x x :y y :width width :height height :rx 2 :ry 2
             :fill "color-mix(in srgb,var(--us-selection-rect-875f4407) 3%,transparent)" :stroke :none
             :pointer-events :none}]
     [:rect {:x (+ x (/ w 2)) :y (+ y (/ w 2)) :width (- width w) :height (- height w) :rx 2 :ry 2
             :fill :none :stroke "var(--us-selection-rect-875f4407)" :stroke-width w :pointer-events :none}]]))

(defn- strip
  "A white bar round the outer box `{:x :y :width :height}`, with the
  children drawn in it."
  [vk {:keys [x y width height]} & children]
  (into [:g {:on-mouse-enter #(flow/dispatch-sync ::viewport/set-pointer-over-canvas vk false :quiet)
             :on-mouse-leave #(flow/dispatch-sync ::viewport/set-pointer-over-canvas vk true :quiet)}
         [:rect {:x (+ x 0.5) :y (+ y 0.5) :width (dec width) :height (dec height) :rx 4 :ry 4
                 :fill "var(--us-bg-raised-fb5336af)" :stroke "rgb(224,231,236)" :stroke-width 1
                 :style {:filter "drop-shadow(0 1.5px 2.5px rgba(0,0,0,0.05))"}}]]
        children))

(defn- grip
  "A button over `box` that `on-click` presses, selected or not; `icon` draws
  at its center."
  [{:keys [x y width height]} selected? on-click icon]
  (let [cx (+ x (/ width 2)) cy (+ y (/ height 2))]
    [:g {:cursor :pointer
         :on-mouse-down (fn [^js e] (.stopPropagation e))
         :on-click (fn [^js e] (.stopPropagation e) (on-click e))}
     [:rect {:x x :y y :width width :height height :rx 3 :ry 3
             :fill (if selected? purple "rgba(0,0,0,0)")}]
     (when icon
       [:g {:fill (if selected? "#fff" purple) :pointer-events :none}
        (icon cx cy)])]))

(defn- bars-icon
  "Three bars side by side (a column's grip) or stacked (a row's)."
  [vertical?]
  (fn [cx cy]
    (if vertical?
      (for [dx [-5 -1 3]] ^{:key dx} [:rect {:x (+ cx dx) :y (- cy 3) :width 2 :height 6 :rx 0.5}])
      (for [dy [-5 -1 3]] ^{:key dy} [:rect {:x (- cx 3) :y (+ cy dy) :width 6 :height 2 :rx 0.5}]))))

(defn- one-bar-icon [cx cy] [:rect {:x (- cx 1) :y (- cy 4) :width 2 :height 8 :rx 0.5}])
(defn- dash-icon [cx cy] [:rect {:x (- cx 3) :y (- cy 1) :width 6 :height 2 :rx 0.5}])

(defn- plus-icon [cx cy]
  [:g {:stroke purple :stroke-width 2 :fill :none :pointer-events :none}
   [:line {:x1 (- cx 4) :x2 (+ cx 4) :y1 cy :y2 cy}]
   [:line {:x1 cx :x2 cx :y1 (- cy 4) :y2 (+ cy 4)}]])

(defn- plus-strip [vk {:keys [x y width height] :as box} on-click]
  [:g {:cursor :pointer :on-mouse-down (fn [^js e] (.stopPropagation e))
       :on-click (fn [^js e] (.stopPropagation e) (on-click))}
   [strip vk box [plus-icon (+ x (/ width 2)) (+ y (/ height 2))]]])

(defn- grips [vk table sel]
  (let [{:keys [x y width height]} (get-in table [:data :rect])
        id (:item-id table)
        [row-ids col-ids] (select/dims table)
        {:keys [r0 r1 c0 c1]} (select/bounds sel)
        nr (count row-ids) nc (count col-ids)
        all? (select/all-selected? table sel)
        cols-sel? (or all? (= :cols (:kind sel)))
        rows-sel? (or all? (= :rows (:kind sel)))
        ;; A press takes in `from` to `to`; with shift, from where the selection began.
        take-in (fn [kind from to ^js e]
                  (let [anchor (if (and (.-shiftKey e) (= kind (:kind sel))) (:anchor sel) from)]
                    (flow/dispatch ::select/select id anchor to kind)))
        top {:x (dec x) :y (- y 30) :width (+ width 2) :height 20}
        left {:x (- x 30) :y (dec y) :width 20 :height (+ height 2)}
        col-box (fn [i] (let [{cx :x cw :width} (get-in table [:data :cols (nth col-ids i)])]
                          {:x (+ x cx -2) :width (+ cw 4)}))
        row-box (fn [i] (let [{ry :y rh :height} (get-in table [:data :rows (nth row-ids i)])]
                          {:y (+ y ry -2) :height (+ rh 4)}))
        ;; The selected columns (or rows) are one button between the first and last.
        col-union (when cols-sel?
                    (let [a (col-box c0) b (col-box c1)]
                      {:x (:x a) :width (- (+ (:x b) (:width b)) (:x a))}))
        row-union (when rows-sel?
                    (let [a (row-box r0) b (row-box r1)]
                      {:y (:y a) :height (- (+ (:y b) (:height b)) (:y a))}))]
    [:g {:data-wc "table-grips"}
     [strip vk top
      (for [i (range nc)
            :when (not (and cols-sel? (<= c0 i c1)))]
        ^{:key i}
        [grip (assoc (col-box i) :y (inc (:y top)) :height 18)
         false #(take-in :cols [0 i] [(dec nr) i] %) (bars-icon true)])
      (when col-union
        ^{:key :selected}
        [grip (assoc col-union :y (inc (:y top)) :height 18)
         true #(take-in :cols [0 c0] [(dec nr) c1] %) (if all? dash-icon (bars-icon true))])]
     [strip vk left
      (for [i (range nr)
            :when (not (and rows-sel? (<= r0 i r1)))]
        ^{:key i}
        [grip (assoc (row-box i) :x (inc (:x left)) :width 18)
         false #(take-in :rows [i 0] [i (dec nc)] %) (if (zero? i) one-bar-icon (bars-icon false))])
      (when row-union
        ^{:key :selected}
        [grip (assoc row-union :x (inc (:x left)) :width 18)
         true #(take-in :rows [r0 0] [r1 (dec nc)] %)
         (cond (and (zero? r0) (zero? r1)) one-bar-icon
               all? nil
               :else (bars-icon false))])
      (when (and all? (pos? nr))
        ;; The header's grip shows through the merged button.
        (let [b (row-box 0)]
          ^{:key :header-icon}
          [:g {:fill "#fff" :pointer-events :none}
           (one-bar-icon (+ (:x left) 10) (+ (:y b) (/ (:height b) 2)))]))]
     [plus-strip vk {:x (+ x width 12) :y (dec y) :width 20 :height (+ height 2)}
      #(flow/dispatch :board.table.ops/add-column vk id)]
     [plus-strip vk {:x (dec x) :y (+ y height 12) :width (+ width 2) :height 20}
      #(flow/dispatch :board.table.ops/add-row vk id)]]))

(defmethod selection-views/object-selection* :fresh-table [vk object]
  (let [sel (<sub ::select/selection vk (:item-id object))]
    [:<>
     [outline (if sel
                (select/rect object sel)
                (let [{:keys [x y width height]} (get-in object [:data :rect])]
                  {:x (inc x) :y (inc y) :width (- width 2) :height (- height 2)}))]
     (when sel [grips vk object sel])]))

;; The bar of grips along the table's top, which the context bar stays clear of.
(defmethod frame/contextbar-collision-rects :fresh-table [object]
  (let [{:keys [x y width]} (get-in object [:data :rect])]
    [{:x x :y (- y 30) :width width :height 30}]))
