(ns template.builtin.build
  "Makes the objects of a built-in template from its data: a list of plain maps
  (sections, stickies, shapes, text, connectors, tables), each placed where the data says. They are
  the objects the tools make (the same defaults and renderers as an object a person adds), drawn,
  with the tables' rows and heads beside them, for a board `file-id`; what a template board's
  children are for the thumbnail, the preview and Use.

  An object is {:t kind :id key? :x :y :w :h ...}:
    :section   :title :color
    :sticky    :text :color :size
    :text      :text :size :align :color :bold?
    :shape     :shape (:rect :ellipse :diamond ...) :text :color :deco (:fill :outline) :size
    :connector :from :to (ids) :from-side :to-side (:top :right :bottom :left) :kind (:straight :elbow) :text
    :table     :cols [widths] :rows [[text ...] ...] :header? (the first row is a head)
  and any object may be {:tip? true} guidance, {:in id} inside a section (its x and y then count from
  the section's top left corner), {:angle n} turned."
  (:require [account.state.user]
            [board.clipboard.apps.build :as build]
            [board.clipboard.apps.table :as table]
            [board.connector.model :as connector-model]
            [board.connector.state.add :as connector-add]
            [board.movable.state.add :as movable-add]
            [board.object.render :as render]
            [board.simple-note.state :as simple-note]
            [board.text.state :as text-state]
            [geom.rect :as rect]
            [theme.state]
            [uni.flow :as flow]))

(defn- content [text] (build/lines-content (str text)))

(defn- styled
  "`object` with the style the data asks for."
  [object {:keys [color size align valign bold? deco tip? in angle]}]
  (cond-> object
    color (assoc-in [:data :style :color] color)
    size (assoc-in [:data :style :font-size] size)
    align (assoc-in [:data :style :text-align] align)
    valign (assoc-in [:data :style :vertical-align] valign)
    deco (assoc-in [:data :style :deco] deco)
    tip? (assoc-in [:data :tip?] true)
    angle (assoc-in [:data :angle] angle)))

(defn- box [{:keys [x y w h]}] {:x x :y y :width w :height h})

(defn- sticky [db vid {:keys [text] :as o}]
  (let [r (box (merge {:w 200 :h 200} o))]
    (-> (simple-note/new-note db vid {})
        (update :data dissoc :autosize)
        (assoc-in [:data :style :show-author?] false)
        (assoc-in [:data :style :autosize-text?] true)
        (assoc-in [:data :style :text-align] :left)
        (assoc-in [:data :style :vertical-align] :top)
        (assoc-in [:data :content] (content text))
        (build/placed r 0)
        (styled o))))

(defn- text-object [db vid {:keys [text] :as o}]
  (let [r (box (merge {:w 300 :h 40} o))]
    (-> (movable-add/new-object db {:type :text} vid)
        (update :data dissoc :autosize)
        (assoc-in [:data :rect] r)
        (assoc-in [:data :content] (content text))
        (assoc-in [:data :style :font-size] (or (:size o) :m))
        (styled (dissoc o :size)))))

(defn- shape [db vid {:keys [shape text] :as o}]
  (let [r (box (merge {:w 160 :h 100} o))]
    (-> (movable-add/new-unstyled-object db {:type :shape :shape-type (or shape :rect)} vid)
        (update :data dissoc :ideal-size)
        (build/placed r 0)
        (assoc-in [:data :style :deco] :fill)
        (assoc-in [:data :style :color] :white)
        (assoc-in [:data :content] (when (seq text) (content text)))
        (styled o))))

(defn- section [db vid {:keys [title] :as o}]
  (let [r (box (merge {:w 400 :h 400} o))]
    (-> (movable-add/new-unstyled-object db {:type :frame} vid)
        (assoc-in [:data :rect] r)
        (assoc-in [:data :text] title)
        (assoc-in [:data :content] nil)
        (assoc-in [:data :style :color] (or (:color o) :light-gray))
        (styled (dissoc o :color)))))

(defn- side-pos
  "The middle of `side` of the rect of `object`."
  [object side]
  (let [{:keys [x y width height]} (get-in object [:data :rect])]
    (case side
      :top {:x (+ x (/ width 2)) :y y}
      :bottom {:x (+ x (/ width 2)) :y (+ y height)}
      :left {:x x :y (+ y (/ height 2))}
      :right {:x (+ x width) :y (+ y (/ height 2))})))

(defn- connector [db vk lookup {:keys [from to from-side to-side kind text] :as o}]
  (let [a (lookup from) b (lookup to)
        dx (- (+ (get-in b [:data :rect :x]) (/ (get-in b [:data :rect :width]) 2))
              (+ (get-in a [:data :rect :x]) (/ (get-in a [:data :rect :width]) 2)))
        dy (- (+ (get-in b [:data :rect :y]) (/ (get-in b [:data :rect :height]) 2))
              (+ (get-in a [:data :rect :y]) (/ (get-in a [:data :rect :height]) 2)))
        horizontal? (> (js/Math.abs dx) (js/Math.abs dy))
        from-side (or from-side (if horizontal? (if (pos? dx) :right :left) (if (pos? dy) :bottom :top)))
        to-side (or to-side (if horizontal? (if (pos? dx) :left :right) (if (pos? dy) :top :bottom)))
        c (-> (let [p (side-pos a from-side) q (side-pos b to-side)
                    c (connector-add/preview db vk {:id (random-uuid) :connector-type (or kind :straight)
                                                    :from (connector-add/end p a) :to (connector-add/end q b)})]
                (-> c
                    (update :data dissoc :text-anchor)
                    (assoc-in [:data :rect] (build/points-rect [p q]))))
              (assoc-in [:data :style :color] (or (:color o) :silver)))]
    (cond-> c (seq text) (assoc-in [:data :content] (content text)))))

(defn- table-object [db vk theme {:keys [cols rows header?] :as o}]
  (let [cell-h 36
        w (reduce + cols)
        r {:x (:x o) :y (:y o) :width w :height (* cell-h (count rows))}
        {:keys [object items]}
        (table/make db (:file-id vk) r cols
                    {:head-style {:deco (if header? :fill :hide) :color (if header? :silver :white)} :table-style {:deco :outline}}
                    rows
                    (fn [row _ _ ci _]
                      (table/cell theme (content (nth row ci "")) {})))]
    {:object (-> object (text-state/set-font-size (or (:size o) :s)) (styled (dissoc o :size :color)))
     :items items}))

(defn objects
  "{:objects [object] :table-items [item]} of template data `spec` (a vector of the maps above) for
  board `file-id`, as drawn in its theme. The ids are new ones on every call."
  [db file-id spec]
  (let [vk {:file-id file-id}
        theme (flow/sub db :theme.state/theme file-id)
        state (reduce
               (fn [{:keys [objects order table-items ids] :as st} {:keys [t id in] :as o}]
                 (let [;; An object in a section is placed from the section's top left corner.
                       parent (get objects (get ids in))
                       o (if (and parent (:x o))
                           (-> o (update :x + (get-in parent [:data :rect :x])) (update :y + (get-in parent [:data :rect :y])))
                           o)
                       made (case t
                              :section (section db file-id o)
                              :sticky (sticky db file-id o)
                              :text (text-object db file-id o)
                              :shape (shape db file-id o)
                              :connector (connector db vk #(get objects (get ids %)) o)
                              :table (table-object db vk theme o))
                       {object :object items :items} (if (= :table t) made {:object made})
                       object (cond-> object
                                (and in (get ids in)) (assoc-in [:data :parent-object-id] (get ids in)))
                       oid (:item-id object)]
                   (cond-> (-> st
                               (assoc-in [:objects oid] object)
                               (update :order conj oid)
                               (update :table-items into items))
                     id (assoc-in [:ids id] oid))))
               {:objects {} :order [] :table-items [] :ids {}} spec)
        ;; Connectors name their ends by the data's ids: they have been joined to the objects by now.
        by-id (merge (:objects state) (into {} (map (juxt :item-id identity)) (:table-items state)))
        ctx {:theme theme :user-id (flow/sub db :account.state.user/user-id)
             :lookup by-id
             :siblings (connector-model/items-siblings (:objects state))}
        drawn (mapv #(render/render-object (get (:objects state) %) ctx) (:order state))]
    {:objects drawn :table-items (:table-items state)}))
