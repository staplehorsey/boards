(ns board.plan.task.object
  "Card objects (object type :task): a card on a board, drawn as a rounded
  tile with its title. Original: the :task renderer ysf with wsf, rsf, Arf,
  w1, Grf and Mrf (main.js:271791, 271769, 256300-256440).
  The footer shows the bell and the assignee.
  TODO(port): blocked on task data the port does not have: the footer's tags,
  due date, and the comment, description, embed and checklist badges read
  what a task item keeps for them (tags and due dates, a description with
  checklists, comment counts), and the task page has no editors for those
  yet; nothing creates that data, and the reference offline cannot either
  (its tags button is disabled), so there is nothing to compare a drawing
  against. The DELETED and ARCHIVED stamps (ssf) wait on archiving, which
  has no UI here, and the card images on cards holding images."
  (:require [board.object.render :as render]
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

(defn card-color [object] (get-in object [:data :style :color] :blue))

(defn- color-pair [tok color theme]
  [(token/token-str tok color) (token/token->csscol tok color theme :light)])

(def ^:private bell-path
  "M4.867 12.844c.267.638.652 1.167 1.115 1.535.462.369.987.562 1.522.562.534 0 1.06-.193 1.522-.562.463-.368.847-.897 1.115-1.535M1.447 11.06a.743.743 0 0 0-.122.774.7.7 0 0 0 .255.312.68.68 0 0 0 .378.117h11.09c.134 0 .266-.04.378-.117a.7.7 0 0 0 .256-.311.74.74 0 0 0-.121-.774c-.922-.986-1.9-1.494-1.9-5.265 0-1.334-.437-2.614-1.217-3.557S8.606.766 7.503.766s-2.16.53-2.94 1.473-1.219 2.223-1.219 3.557c0 3.771-.978 4.28-1.897 5.264")

(def ^:private avatar-path
  "m15.046 15.206-.638-1.117a2.72 2.72 0 0 0-2.36-1.37h-3.88c-1.088 0-2.07.648-2.5 1.648l-.46 1.074m0 0A7.22 7.22 0 0 0 10 17.25a7.23 7.23 0 0 0 5.046-2.044 7.25 7.25 0 1 0-9.838.235Zm6.863-7.254a2.071 2.071 0 1 1-4.142 0 2.071 2.071 0 0 1 4.142 0Z")

(defn footer
  "The bell (when the user follows the card) and the assignee button.
  Original: the footer badges (elh) and the assignee (lsf, isf)."
  [object {:keys [theme user-id initials]} {:keys [x y width height left bottom tail]} short bg-tok bg]
  (let [[badge-tok badge] (color-pair :card-badge (card-color object) theme)
        ref (get-in object [:data :task-ref])
        bell? (and user-id (contains? (set (:followers ref)) user-id))
        assignee (:assigned-to ref)
        fade-id (str "fade-" short)
        mask-id (str "mask-" short)
        footer-clip (str short "-clip")
        a (- (:right (padding (card-size object))) 25)
        ax (- (+ x width) 20 a)
        ay (+ y a)]
    [:g
     [:clipPath {:id footer-clip}
      [:rect {:x (+ x left -1) :y (- (+ y height) bottom) :width (- width left) :height (dec bottom) :rx 3 :ry 3}]]
     [:g {:clip-path (str "url(#" footer-clip ")")}
      (when bell?
        [:g
         [:rect {:height 21 :width 19 :x (+ x left -2) :y (+ y height (- bottom) tail -2) :fill-opacity 0}]
         [:g {:transform (str "translate(" (+ x left) " " (+ y (- height bottom) tail) ")")}
          [:path {:d bell-path :stroke-width 1.5 :fill "none" :data-stroke badge-tok :stroke badge}]]])
      [:defs [:linearGradient {:id fade-id}
              [:stop {:offset "0%" :stop-opacity 0 :data-stop-color bg-tok :stop-color bg}]
              [:stop {:offset "100%" :stop-opacity 1 :data-stop-color bg-tok :stop-color bg}]]]
      [:rect {:x (- (+ x width) left) :width left :y (- (+ y height) bottom) :height bottom
              :fill (str "url(#" fade-id ")") :rx 3 :ry 3}]]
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
                :data-stroke badge-tok :stroke badge}])]]))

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