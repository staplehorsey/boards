(ns template.builtin.kit
  "Small constructors for the data of the built-in templates (template.builtin.data.*): each makes
  one of the maps template.builtin.build reads.")

(defn sticky
  ([x y text] (sticky x y text :yellow))
  ([x y text color] {:t :sticky :x x :y y :w 180 :h 140 :text text :color color :size :s})
  ([x y text color extra] (merge (sticky x y text color) extra)))

(defn tip
  "A sticky of guidance, which Use without tips leaves out."
  [x y text]
  (sticky x y text :orange {:tip? true :w 240 :h 150}))

(defn section
  ([id x y w h title] (section id x y w h title :light-gray))
  ([id x y w h title color] {:t :section :id id :x x :y y :w w :h h :title title :color color}))

(defn label
  ([x y w text] (label x y w text :l1 nil))
  ([x y w text size align] (cond-> {:t :text :x x :y y :w w :h 40 :text text :size size}
                             align (assoc :align align))))

(defn title
  "The heading of a board: a large text at its top left."
  [x y w text]
  (label x y w text :l2 :left))

(defn box
  ([id shape x y w h text] (box id shape x y w h text :white))
  ([id shape x y w h text color] {:t :shape :id id :shape shape :x x :y y :w w :h h :text text :color color :deco :fill})
  ([id shape x y w h text color deco] {:t :shape :id id :shape shape :x x :y y :w w :h h :text text :color color :deco deco}))

(defn link
  ([from to] {:t :connector :from from :to to :kind :elbow})
  ([from to text] {:t :connector :from from :to to :kind :elbow :text text})
  ([from to text kind] {:t :connector :from from :to to :kind kind :text text}))

(defn straight [from to] {:t :connector :from from :to to :kind :straight})

(defn table
  ([x y cols rows] {:t :table :x x :y y :cols cols :rows rows :header? true})
  ([x y cols rows header?] {:t :table :x x :y y :cols cols :rows rows :header? header?}))

(defn in
  "`objects` inside section `id`."
  [id objects]
  (map #(assoc % :in id) objects))

(defn stickies
  "A row of stickies from (x, y), `gap` apart: [[text color] ...] or texts."
  [x y gap items]
  (map-indexed (fn [i item]
                 (let [[text color] (if (vector? item) item [item :yellow])]
                   (sticky (+ x (* i gap)) y text color)))
               items))

(defn column
  "A column of stickies from (x, y), `gap` apart."
  [x y gap items]
  (map-indexed (fn [i item]
                 (let [[text color] (if (vector? item) item [item :yellow])]
                   (sticky x (+ y (* i gap)) text color)))
               items))
