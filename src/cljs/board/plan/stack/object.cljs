(ns board.plan.stack.object
  "Stack objects (object type :stack): a column of cards under a centered
  bold title. Original: the :stack renderer bVc (main.js:241371) with
  QUc/TUc/UUc (the grid its cards sit in) and the stack methods at
  main.js:461112-461220.
  TODO(port): the \"N more\" button and the stack panel that lists cards
  past the ones that fit, and the slots shown while a card is dragged."
  (:require [board.object.render :as render]
            [board.text.layout :as layout]
            [theme.model.token :as token]))

(def card-sizes
  "The size of a card in a stack by the stack's size. Original: MUc."
  {:xs {:width 216 :height 44} :s {:width 216 :height 48} :m {:width 216 :height 108} :l0 {:width 216 :height 228}})

(def default-size :m)

(def title-font-size "Original: oJ." 21)

(def title-height "The least height of the title's box. Original: nL." 36)

(defn stack-size [object]
  (let [s (get-in object [:data :size])] (if (contains? card-sizes s) s default-size)))

(defn slot-size
  "A card's slot: the card and the gap after it. Original: NUc."
  [size]
  (let [{:keys [width height]} (card-sizes size)] {:width (+ width 12) :height (+ height 12)}))

(defn initial-height
  "A new stack takes four slots. Original: UUc."
  []
  (+ 60 (* 4 (:height (slot-size default-size))) 48))

(defn initial-width [] (+ 12 (:width (slot-size default-size))))

(defn grid
  "Where a stack's cards go: the area below the title, how many columns and
  rows of slots it holds and the card size. Original: QUc."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])
        area {:x (+ x 12) :y (+ y 60) :width (- width 12) :height (- height 60 48)}
        slot (slot-size (stack-size object))
        rows (js/Math.floor (/ (:height area) (:height slot)))
        cols (js/Math.round (/ (:width area) (:width slot)))]
    {:area area :rows rows :cols cols :capacity (* rows cols)
     :card {:width (- (/ (:width area) cols) 12) :height (- (:height slot) 12)}}))

(defn card-rect
  "The rect of the card at `index` in `object`'s grid, nil when it is past
  the slots. Original: F1 with TUc."
  [object index]
  (let [{:keys [area cols card capacity]} (grid object)]
    (when (< index capacity)
      {:x (js/Math.round (+ (:x area) (* (mod index cols) (+ (:width card) 12))))
       :y (+ (:y area) (* (quot index cols) (+ (:height card) 12)))
       :width (js/Math.round (:width card)) :height (:height card)})))

(defn- bold
  "The blocks with their content in bold."
  [object]
  (update-in object [:data :content]
             (fn [content] (update-vals content #(update % :content (fn [c] [(into [:b] c)]))))))

(defn- strip-mark-groups
  "The gfx without the groups of text marks: the stack's bold is its style,
  not a mark."
  [gfx]
  (cond (and (vector? gfx) (= 3 (count gfx)) (= :g (first gfx)) (map? (second gfx)) (= [:id] (keys (second gfx))))
        (strip-mark-groups (nth gfx 2))
        (vector? gfx) (into [] (map strip-mark-groups) gfx)
        :else gfx))

(defn- fade-id [object] (str (:item-id object) "-tf"))

(defn title-box
  "Where the title goes: between the room the buttons take."
  [object]
  (let [{:keys [x y width]} (get-in object [:data :rect])]
    {:x (+ x 60) :y (+ y 12) :width (- width 120) :height title-height}))

(defmethod render/render-object :stack [object {:keys [theme]}]
  (let [{:keys [x y width height] :as r} (get-in object [:data :rect])
        size (stack-size object)
        [bg-tok bg] [(token/token-str :stack-bg :white) (token/token->csscol :stack-bg :white theme :light)]
        text-col [(token/token-str :stack-text :default) (token/token->csscol :stack-text :default theme :light)]
        ;; The title sits between the room the buttons take.
        box (title-box object)
        laid-out (render/lay-out (bold object) title-font-size (:width box))
        lines-h (reduce + (map (comp layout/lines-height :lines) laid-out))
        top (+ (:y box) (/ (- title-height lines-h) 2))
        widest (reduce max 0 (map (comp layout/text-width :lines) laid-out))
        left (+ (:x box) (/ (- (:width box) widest) 2))
        line-x (fn [line] (+ (:x box) (/ (- (:width box) (:width line)) 2)))
        text-rect {:x left :y (:y box) :width widest :height title-height}
        view {:x (+ x 6) :y (+ y 12) :width (- width 12) :height 36}
        fade {:x (- (+ (:x view) (:width view)) 24) :y (:y view) :width 24 :height (:height view)}
        ;; Each block's rect, centered like the text.
        content (first (reduce (fn [[content ty] {:keys [id lines]}]
                                 (let [h (layout/lines-height lines)
                                       w (layout/text-width lines)
                                       bx (+ (:x box) (/ (- (:width box) w) 2))
                                       br {:x bx :y (:y box) :width w :height (max h title-height)}]
                                   [(update content id assoc :rect br :text-rect br) (+ ty h)]))
                               [(get-in object [:data :content]) top] laid-out))]
    (-> object
        (assoc-in [:data :size] size)
        (assoc-in [:data :content] content)
        (assoc-in [:data :text-rect] text-rect)
        (assoc-in [:data :hitboxes] nil)
        (assoc-in [:data :ref-item-deps] nil)
        (assoc-in [:data :gfx]
                  [:g
                   [:rect {:x x :y y :width width :height height :rx 3 :ry 3 :data-fill bg-tok :fill bg}]
                   [:svg {:x (:x view) :y (:y view) :width (:width view) :height (:height view)
                          :view-box (str (:x view) " " (:y view) " " (:width view) " " (:height view))}
                    (strip-mark-groups (render/text-gfx laid-out top title-font-size line-x text-col))]
                   [:defs [:linearGradient {:id (fade-id object) :gradientUnits "userSpaceOnUse"
                                            :x1 (:x fade) :x2 (+ (:x fade) (:width fade)) :y1 (:y fade) :y2 (:y fade)}
                           [:stop {:offset 0 :stop-opacity 0 :data-stop-color bg-tok :stop-color bg}]
                           [:stop {:offset 1 :stop-opacity 1 :data-stop-color bg-tok :stop-color bg}]]]
                   [:rect {:x (:x fade) :y (:y fade) :width (:width fade) :height (:height fade)
                           :fill (str "url(#" (fade-id object) ")")}]])
        (assoc-in [:data :rect] r))))

(defn add-button-rect
  "The plus button's hit area. Original: XUc with WUc."
  [object]
  (let [{:keys [x y]} (get-in object [:data :rect])] {:x x :y y :width 60 :height 60}))

(defn add-button-circle
  "The plus button's circle. Original: WAh."
  [object]
  (let [{:keys [x y]} (get-in object [:data :rect])] {:cx (+ x 30) :cy (+ y 30) :r 17.5}))

(defn more-button-rect
  "Where the \"N more\" button is: the strip along the bottom. Original: VUc."
  [object]
  (let [{:keys [x y width height]} (get-in object [:data :rect])]
    {:x (+ x 12) :y (- (+ y height) 12 36) :width (- width 24) :height 36}))
