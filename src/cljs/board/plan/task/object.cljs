(ns board.plan.task.object
  "Card objects (object type :task): a card on a board, drawn as a rounded
  tile with its title. Original: the :task renderer ysf with wsf, rsf, Arf,
  w1, Grf and Mrf (main.js:271791, 271769, 256300-256440).
  TODO(port): the footer (assignee, tags, due date, badges, the bell), the
  archived and deleted stamps, card images and the stack layout (a card in a
  stack is drawn by the stack)."
  (:require [board.object.render :as render]
            [items.model :as model]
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

(defn card-color [object] (get-in object [:data :style :color] :blue))

(defn- color-pair [tok color theme]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(defmethod render/render-object :task [object {:keys [theme]}]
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
        laid-out (render/lay-out object font text-w)
        tx (+ x left)
        ty (+ y top)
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
                     [:rect {:x fade-x :y y :width right :height height :fill (str "url(#" fade-id ")") :rx 3 :ry 3}]]]])))))