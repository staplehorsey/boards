(ns board.simple-note.state
  "The sticky note tool. Original: $5 (main.js:461599-461621)."
  (:require [account.state.user]
            [board.voting.state]
            [board.group.state :as group]
            [board.contextbar.state.frame :as frame]
            [board.input.state :as input]
            [board.movable.state.add :as add]
            [board.object.model.default-style :as default-style]
            [board.object.state.add :as object-add]
            [board.object.state.default-style]
            [board.object.state.transient :as transient]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.viewport.state :as viewport]
            [geom.rect :as rect]
            [items.state.select]
            [theme.model]
            [theme.state]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :simple-note [k]
  {:key k :type :simple-note :icon :obj-sticky-20 :cursor add/crosshair-cursor :tooltip "Sticky note"
   :no-object-select? true :shortcut ["N"]})

;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-simple-note-tool (fn [db & {:as opts}] (add/select-placement-tool db :simple-note opts)))

(flow/reg-sub ::last-color-choice ::last-color-choice)

(defn set-last-color-choice
  "Original: v3d."
  [db color]
  (assoc db ::last-color-choice color))

(flow/reg-event ::set-last-color-choice set-last-color-choice)

(def ^:private template-data
  "The data a new sticky's saved style is looked up by. Original: A3d."
  {:object-type :simple-note})

(flow/reg-sub ::saved-default-style
              ;; The open board's saved sticky style. Original: o3d.
              (fn [db] (flow/sub db :board.object.state.default-style/get-saved-default-style
                                 {:data template-data} (flow/sub db :items.state.select/item-id))))

(flow/reg-sub ::saved-default-color
              ;; Original: w3d.
              (fn [style] (get-in style [:style :color]))
              [::saved-default-style])

(flow/reg-sub ::active-color
              ;; Original: z3d.
              (fn [{:keys [last-color-choice saved-default-color]}]
                (or last-color-choice saved-default-color :dark-purple))
              {:last-color-choice [::last-color-choice] :saved-default-color [::saved-default-color]})

;; The last color picked wins over the board's saved sticky color. Original: C3d.
(defmethod add/styled-new-object :simple-note [_ db object]
  (if-let [color (::last-color-choice db)]
    (assoc-in object [:data :style :color] color)
    object))

(def colors
  "The sticky note palette in toolbar order, before the theme's custom colors
  (:theme.state/picker-colors-ordered). Original: $W.SGb."
  theme.model/picker-colors)

(flow/reg-sub ::simple-note-colors
              ;; The sticky note tool's colors. Original: q3d.
              identity
              (fn [file-id] [:theme.state/picker-colors-ordered file-id]))

(defmethod add/new-object-data :simple-note [_ db]
  ;; Original: A3d and C3d (the saved default style).
  {:object-type :simple-note
   ;; The sticky template's paragraph has a plain index (A3d).
   :content (add/template-block :simple-note #(hash-map (random-uuid) {:tag :p :idx "12" :content []}))
   :rect {:width 240 :height 240}
   :style {:color (or (::last-color-choice db) :dark-purple)
           :autosize-text? true :show-author? true :font-size :l1}
   :autosize true
   :v 91
   :follower-ids (set (keep identity [(flow/sub db :account.state.user/user-id)]))
   :hitboxes nil
   :ref-item-deps nil})


;; Whether the quick add buttons show: not while a voting session runs on the
;; board. Original: s3d (:board.simple-note.state/show-quickadd?).
(flow/reg-sub ::show-quickadd?
              (fn [voting-in-progress? _file-id] (not voting-in-progress?))
              (fn [file-id] [:board.voting.state/in-progress? file-id]))

;; Original: YUm :simple-note.
(defmethod frame/quickadd-visible? :simple-note [object _]
  (flow/sub @flow/app-db ::show-quickadd? (:parent-id object)))


;; A placed sticky remembers the size it was placed at.
(defmethod placeholder/on-add-placeholder :simple-note [object _]
  (assoc-in object [:data :ideal-size] (select-keys (get-in object [:data :rect]) [:width :height])))

;; ---------------------------------------------------------------------------
;; Adding a sticky next to another (alt-arrows)

(defn- deep-merge [a b]
  (merge-with (fn [x y] (if (and (map? x) (map? y)) (deep-merge x y) y)) a b))

(defn new-note
  "A new sticky with `data` merged over the tool's template. Original: C3d."
  [db board-id data]
  (let [template (add/new-object db {:type :simple-note} board-id)
        color (or (get-in data [:style :color]) (::last-color-choice db) (get-in template [:data :style :color]))
        user-id (flow/sub db :account.state.user/user-id)
        data (cond-> (assoc-in (merge (default-style/default-style-data template) data) [:style :color] color)
               user-id (assoc :follower-ids #{user-id}))]
    (update template :data deep-merge data)))

(defn add-new-note
  "Adds a sticky (into the object it lies in), selects it and starts editing
  it. Original: D3d."
  [db vk data]
  (let [note (new-note db (:file-id vk) data)
        items (get-in db [:items (:file-id vk) :woc :items])
        note (if-let [p (group/calc-parent-id items note)] (assoc-in note [:data :parent-object-id] p) note)]
    (-> (object-add/add-object db note)
        (viewport/scroll-object-into-view vk note)
        (selection/select-object vk note)
        (set-last-color-choice (get-in note [:data :style :color]))
        (input/set-input-object-id (:item-id note) vk :autoselect :all :force? true))))

(flow/reg-event ::add-new-note add-new-note)

(defn- next-to
  "`r` moved past `from` in direction `dir`, `dist` apart. Original: f1d."
  [from r dir dist]
  (case dir
    :up (assoc r :y (- (:y from) dist (:height r)))
    :down (assoc r :y (+ (:y from) (:height from) dist))
    :left (assoc r :x (- (:x from) dist (:width r)))
    :right (assoc r :x (+ (:x from) (:width from) dist))))

(defn- overlapping
  "Objects other than `skip` that overlap `r`. Original: CVg (over the
  spatial index, BK)."
  [db board-id r skip]
  (for [[id o] (get-in db [::transient/objects board-id])
        :let [or (get-in o [:data :rect])]
        :when (and (not (skip id)) (not (:deleted o)) (rect/rect? or) (rect/intersects? or r))]
    id))

(defn note-in-direction
  "The data of a sticky beside `note` in `dir`, past objects in the way (not
  counting the note's own parents and children), for add-new-note; the
  section the note is in grows to take it. Original: FVg with
  :find-free-position?, DVg, C1d."
  [db vk note dir]
  (let [board-id (:file-id vk)
        items (get-in db [:items board-id :woc :items])
        ancestors (take-while some? (rest (iterate #(get items (get-in % [:data :parent-object-id])) note)))
        children (for [[id o] items :when (= (:item-id note) (get-in o [:data :parent-object-id]))] id)
        skip (into #{(:item-id note)} (concat (map :item-id ancestors) children))
        r (loop [r (get-in note [:data :rect]) n 0]
            (let [blocked (seq (overlapping db board-id (next-to r r dir 24) skip))
                  r (next-to r r dir 24)]
              (if (or (> n 44) (not blocked)) r (recur r (inc n)))))]
    {:autosize (get-in note [:data :autosize]) :rect r
     :style (select-keys (get-in note [:data :style]) [:color :show-author?])}))
