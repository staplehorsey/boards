(ns board.mindmap.state
  "The mind map tool and adding nodes. Original: GMg (main.js:472718-472750)
  and the node events (add-child-node y0g, add-sibling Bof, the node data
  bof; main.js:270980-271007, 472761-472817).
  TODO(port): adding a parent node (alt-enter), duplicating nodes, keyboard
  navigation, deleting nodes with their subtrees, selecting the parent
  (shift-tab) and layouts (shift-f12)."
  (:require [board.input.state :as input]
            [board.mindmap.layout :as layout]
            [board.movable.state.add :as add]
            [board.object.state.add :as object-add]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [uni.core.str-index :as str-index]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :mindmap [k]
  {:key k :type :mindmap :icon :obj-mind-map-horz-curvy-20 :tooltip "Mind map" :no-object-select? true :shortcut ["M"]})

;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-mindmap-tool (fn [db & {:as opts}] (add/select-placement-tool db :mindmap opts)))

(def branch-colors
  "Level-1 branches take the first of these that the fewest siblings use.
  Original: c5f."
  [:purple :blue :green :orange :yellow :red :dark-purple :whimsy-blue :dark-green :brown :pale-red :default
   :silver :light-gray])

(defn- children [db board-id parent-id]
  (filter #(and (= parent-id (get-in % [:data :parent-object-id])) (not (:deleted %))
                (= :mindmap (get-in % [:data :object-type])))
          (vals (get-in db [:items board-id :woc :items]))))

(defn- next-color
  "Original: d5f."
  [siblings]
  (let [used (frequencies (map #(get-in % [:data :inherited-style :color]) siblings))]
    (first (sort-by #(get used % 0) branch-colors))))

(defn- node-data
  "A new node under `parent`. Original: bof."
  [db parent extra]
  (let [lvl (inc (get-in parent [:data :level] 0))
        own (case lvl
              1 {:color (next-color (children db (:parent-id parent) (:item-id parent)))
                 :side (if (= :vertical (get-in parent [:data :inherited-style :layout])) :bottom :right)}
              nil)]
    (merge-with (fn [a b] (if (and (map? a) (map? b)) (merge a b) b))
           {:object-type :mindmap
            :content {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content []}}
            :autosize true
            :level lvl
            :rect {}
            :inherited-style (merge own (get-in parent [:data :inherited-style]))
            :url nil
            :is-root? false
            :parent-object-id (:item-id parent)
            :only-block-tag :p
            :marks #{}
            :hitboxes nil
            :ref-item-deps nil
            :style nil
            :v 91}
           extra)))

(defn add-child-node
  "Adds a node under `parent-id`, selects it and edits it. Original: y0g."
  [db vk parent-id & {:keys [data]}]
  (if-let [parent (get-in db [:items (:file-id vk) :woc :items parent-id])]
    (let [db (undo/reg-checkpoint db)
          id (random-uuid)
          child {:item-id id :parent-id (:file-id vk) :item-type :object :data (node-data db parent data)}
          db (object-add/add-object db child)
          added (get-in db [:items (:file-id vk) :woc :items id])]
      (-> (selection/select-object db vk added)
          (input/set-input-object-id id vk :force? true :autoselect :all)))
    db))

(flow/reg-event ::add-child-node add-child-node)

(defn add-sibling
  "Adds a node beside `node-id`, just before it (:before) or after it; a
  sibling of the root is its child. Original: Bof."
  [db vk node-id side]
  (if-let [o (get-in db [:items (:file-id vk) :woc :items node-id])]
    (if (zero? (get-in o [:data :level] 0))
      (add-child-node db vk node-id)
      (let [index (get-in db [:items (:file-id vk) :woc :object-index])
            k (get-in o [:data :order])
            order (if (= :before side)
                    (vindex/key-between (vindex/key-before index k) k)
                    (vindex/key-between k (vindex/key-after index k)))]
        (add-child-node db vk (get-in o [:data :parent-object-id])
                        :data {:order order
                               :inherited-style {:side (get-in o [:data :inherited-style :side])}})))
    db))

(flow/reg-event ::add-sibling add-sibling)

(defn- siblings [db board-id object]
  (->> (vals (get-in db [:items board-id :woc :items]))
       (filter #(and (not (:deleted %)) (= :mindmap (get-in % [:data :object-type]))
                     (= (get-in object [:data :parent-object-id]) (get-in % [:data :parent-object-id]))))
       (sort-by #(get-in % [:data :order]) vindex/compare-keys)))

(defn select-closest-node
  "Selects the node before `object` among its siblings, else the one after,
  else its parent (none for a root). Original: kof (main.js:271057)."
  [db vk object]
  (if (zero? (get-in object [:data :level] 0))
    db
    (let [k (get-in object [:data :order])
          sibs (siblings db (:file-id vk) object)
          before (last (filter #(neg? (vindex/compare-keys (get-in % [:data :order]) k)) sibs))
          after (first (filter #(pos? (vindex/compare-keys (get-in % [:data :order]) k)) sibs))
          parent (get-in db [:items (:file-id vk) :woc :items (get-in object [:data :parent-object-id])])]
      (if-let [target (or before after (when-not (:deleted parent) parent))]
        (selection/select-object db vk target)
        db))))

(flow/reg-event ::select-closest-node select-closest-node)

;; ---------------------------------------------------------------------------
;; Moving between nodes with the arrows

(defn- style-of [o k] (or (get-in o [:data :style k]) (get-in o [:data :inherited-style k])))

(def ^:private opposite {:top :bottom :bottom :top :left :right :right :left})

(defn- go-to
  "Selects `target` and scrolls it into view. Original: eof."
  [db vk target]
  (-> (selection/set-selected-object-ids db vk [(:item-id target)])
      (viewport/scroll-object-into-view vk target)))

(defn- sibling
  "The node before (`dir` :prev) or after `object` on its side. Original: gof."
  [db board-id object dir]
  (when (pos? (get-in object [:data :level] 0))
    (let [k (get-in object [:data :order])
          side (style-of object :side)
          sibs (filter #(= side (style-of % :side)) (siblings db board-id object))]
      (if (= :prev dir)
        (last (filter #(neg? (vindex/compare-keys (get-in % [:data :order]) k)) sibs))
        (first (filter #(pos? (vindex/compare-keys (get-in % [:data :order]) k)) sibs))))))

(defn move-to-side
  "An arrow (`side` :left :right :top :bottom) on node `object`: back to its
  parent, to the sibling before or after, or to its first child that way.
  Original: X0g.
  TODO(port): collapsed nodes (OJ) and the vertical layout's own rules."
  [db vk object side]
  (let [board-id (:file-id vk)
        items (get-in db [:items board-id :woc :items])
        parent (get items (get-in object [:data :parent-object-id]))
        layout (or (style-of object :layout) :horizontal)]
    (cond
      (and parent (= side (opposite (style-of object :side))))
      (-> (go-to db vk parent) (input/unset-input-object-id))

      (#{[:horizontal :top] [:vertical :left]} [layout side])
      (if-let [t (sibling db board-id object :prev)] (go-to db vk t) db)

      (#{[:horizontal :bottom] [:vertical :right]} [layout side])
      (if-let [t (sibling db board-id object :next)] (go-to db vk t) db)

      :else
      (if-let [t (first (filter #(and (= (:item-id object) (get-in % [:data :parent-object-id]))
                                      (not (:deleted %)) (= side (style-of % :side)))
                                (sort-by #(get-in % [:data :order]) vindex/compare-keys (vals items))))]
        (go-to db vk t)
        db))))
