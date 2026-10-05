(ns board.mindmap.state
  "The mind map tool and adding nodes. Original: GMg (main.js:472718-472750)
  and the node events (add-child-node y0g, add-sibling Bof, the node data
  bof; main.js:270980-271007, 472761-472817).
  Collapsing nodes: board.mindmap.state.collapse (Jnf, qof, J0g)."
  (:require [board.clipboard.state :as clipboard]
            [board.input.state :as input]
            [board.mindmap.layout :as layout]
            [board.movable.state.add :as add]
            [board.object.state.add :as object-add]
            [board.object.state.move :as move]
            [board.object.state.upd :as upd]
            [board.selection.state :as selection]
            [board.tool.state :as tool]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [items.state :as items]
            [red.hooks :as hooks]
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

(flow/reg-sub ::has-collapse-button?
              ;; Original: Hnf (Gnf): a non-root, uncollapsed node with children.
              (fn [db object]
                (let [{:keys [is-root? style]} (:data object)]
                  (boolean (and (not is-root?) (not (:collapsed? style))
                                (seq (children db (:parent-id object) (:item-id object))))))))

(defn- collapsed?
  "Original: OJ."
  [o]
  (boolean (or (get-in o [:data :style :collapsed?]) (get-in o [:data :inherited-style :collapsed?]))))

(defn next-color
  "Original: d5f."
  [siblings]
  (let [used (frequencies (map #(get-in % [:data :inherited-style :color]) siblings))]
    (first (sort-by #(get used % 0) branch-colors))))

(defn- passed-style
  "The style a node passes to its children. Original: qFc."
  [node]
  (let [style (merge (get-in node [:data :inherited-style]) (get-in node [:data :style]))]
    (cond-> style (not (:collapsed? style)) (dissoc :collapsed?))))

(defn- node-data
  "A new node under `parent`. Original: bof."
  [db parent extra]
  (let [lvl (inc (get-in parent [:data :level] 0))
        own (case lvl
              1 {:color (next-color (children db (:parent-id parent) (:item-id parent)))
                 :side (if (= :vertical (get-in parent [:data :inherited-style :layout])) :bottom :right)}
              nil)]
    (-> (merge-with (fn [a b] (if (and (map? a) (map? b)) (merge a b) b))
           {:object-type :mindmap
            :content {(random-uuid) {:tag :p :idx (str-index/key-between nil nil) :content []}}
            :autosize true
            :level lvl
            :rect {}
            ;; A branch keeps its own side and color; the rest comes down
            ;; from the parent's style.
            :inherited-style (merge own (cond-> (passed-style parent) (= 1 lvl) (dissoc :side :color)))
            :url nil
            :is-root? false
            :parent-object-id (:item-id parent)
            :only-block-tag :p
            :marks #{}
            :hitboxes nil
            :ref-item-deps nil
            :style nil
            :v 91}
           (dissoc extra :content))
    ;; Given content replaces the empty paragraph.
    (cond-> (:content extra) (assoc :content (:content extra))))))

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
  [db vk node-id side & {:keys [data]}]
  (if-let [o (get-in db [:items (:file-id vk) :woc :items node-id])]
    (if (zero? (get-in o [:data :level] 0))
      (add-child-node db vk node-id :data data)
      (let [index (get-in db [:items (:file-id vk) :woc :object-index])
            k (get-in o [:data :order])
            order (if (= :before side)
                    (vindex/key-between (vindex/key-before index k) k)
                    (vindex/key-between k (vindex/key-after index k)))]
        (add-child-node db vk (get-in o [:data :parent-object-id])
                        :data (merge {:order order
                                      :inherited-style {:side (get-in o [:data :inherited-style :side])}}
                                     data))))
    db))

(flow/reg-event ::add-sibling add-sibling)

(defn- inherit-down
  "Gives the nodes under `node` their levels and inherited style again (its
  children here; the hook below carries it further down)."
  [db board-id node]
  (reduce (fn [db kid]
            (let [root? (zero? (get-in node [:data :level] 0))
                  layout (:layout (passed-style node))
                  ;; A branch's side follows the map's layout (e5f).
                  turn (if (= :vertical layout) {:right :bottom :left :top} {:bottom :right :top :left})
                  kid' (-> kid
                           (assoc-in [:data :level] (inc (get-in node [:data :level] 0)))
                           ;; A first-level branch keeps its own side and color.
                           ;; A collapse only reaches the nodes under it while it lasts.
                           (update-in [:data :inherited-style] #(merge (dissoc % :collapsed?)
                                                                       (cond-> (passed-style node) root? (dissoc :side :color))))
                           (cond-> root? (update-in [:data :inherited-style :side] #(get turn % %))))]
              (if (= kid kid') db (upd/update-object db kid'))))
          db (children db board-id (:item-id node))))

;; A node's children follow the style and level it passes down, so a branch
;; color reaches the whole branch.
(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::inherit-down
                (fn [db object before]
                  (if (and (= :mindmap (get-in object [:data :object-type])) before
                           (not (:deleted object))
                           (or (not= (passed-style object) (passed-style before))
                               (not= (get-in object [:data :level]) (get-in before [:data :level]))))
                    (inherit-down db (:parent-id object) object)
                    db)))

(defn add-parent-node
  "Puts a new node in `node-id`'s place with the node under it, then edits
  the new node. On a root, the new node becomes the root (titled \"Mind
  map\"). Original: fof and the re-parenting $nf."
  [db vk node-id]
  (let [board-id (:file-id vk)
        items (get-in db [:items board-id :woc :items])]
    (if-let [c (get items node-id)]
      (let [root? (zero? (get-in c [:data :level] 0))
            parent (get items (get-in c [:data :parent-object-id]))
            id (random-uuid)
            side (get-in c [:data :inherited-style :side])
            data (if root?
                   (-> (:data (add/new-object db {:type :mindmap} board-id))
                       (assoc
                        :content {(random-uuid) {:tag :p :idx (str-index/key-between nil nil)
                                                 :content ["Mind map"]}}
                        :rect (get-in c [:data :rect])
                        ;; The original's root order lands just below the old root.
                        :order (vindex/key-between nil (get-in c [:data :order])))
                       (assoc-in [:inherited-style :side] side))
                   ;; The original passes the node's order, which is taken, so
                   ;; the new node goes on top.
                   (node-data db parent {:inherited-style {:side side}}))
            db (object-add/add-object db {:item-id id :parent-id board-id :item-type :object :data data})
            n (get-in db [:items board-id :woc :items id])
            n-style (merge (get-in n [:data :inherited-style]) (get-in n [:data :style]))
            style (cond-> (merge (get-in c [:data :inherited-style]) n-style)
                    root? (assoc :color (next-color (children db board-id id))))
            c (-> c
                  (assoc-in [:data :parent-object-id] id)
                  (assoc-in [:data :is-root?] false)
                  (assoc-in [:data :level] (inc (get-in n [:data :level] 0)))
                  (assoc-in [:data :inherited-style]
                            (assoc style :side (or side (if (= :vertical (:layout n-style)) :bottom :right)))))
            db (upd/update-object db c)]
        (-> (selection/select-object db vk n)
            (input/set-input-object-id id vk :force? true :autoselect :all)
            (undo/reg-checkpoint)))
      db)))

(flow/reg-event ::add-parent-node add-parent-node)

(defn- fresh-content
  "`content`'s blocks under new ids (the original rebuilds them from hiccup)."
  [content]
  (into {} (map (fn [[_ b]] [(random-uuid) b])) content))

(defn- content-hiccup
  "`content` as hiccup. Original: nFb."
  [content]
  (vec (for [b (sort-by (comp str :idx) (vals content))]
         (into [(:tag b) (dissoc b :tag :idx :content)] (:content b)))))

(defn duplicate-child-node
  "Copies node `node-id` and its subtree just after it, then edits the copy.
  Original: Cof."
  [db vk node-id]
  (let [board-id (:file-id vk)
        o (get-in db [:items board-id :woc :items node-id])
        before (set (keys (get-in db [:items board-id :woc :items])))
        db (add-sibling db vk node-id :after
                        :data (-> (select-keys (:data o) [:icon-name :inherited-style :style :url])
                                  (assoc :content (fresh-content (get-in o [:data :content]))
                                         ;; The original leaves the hiccup it copied the
                                         ;; text through (nFb) in the data.
                                         :hiccup (content-hiccup (get-in o [:data :content])))))
        copy-id (first (remove before (keys (get-in db [:items board-id :woc :items]))))
        subtree (keep #(get-in db [:items board-id :woc :items %]) (move/descendant-ids db board-id [node-id]))
        ids (into {node-id copy-id} (map (fn [d] [(:item-id d) (random-uuid)])) subtree)]
    (if copy-id
      (reduce (fn [db d]
                (object-add/add-object db (-> d
                                              (assoc :item-id (ids (:item-id d)))
                                              (dissoc :created :deleted)
                                              (update-in [:data :parent-object-id] ids))))
              db subtree)
      db)))

(flow/reg-event ::duplicate-child-node duplicate-child-node)

(defn duplicate-selected-node
  "defmod-d on a node: a root copies the whole map, any other node copies
  itself and its subtree beside it. Original: Dof."
  [db vk node-id]
  (if (zero? (get-in db [:items (:file-id vk) :woc :items node-id :data :level] 0))
    (clipboard/duplicate-selected-objects db vk)
    (duplicate-child-node db vk node-id)))

(flow/reg-event ::duplicate-selected-node duplicate-selected-node)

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
  A vertical layout swaps the sibling arrows for left and right. Original: X0g."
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

      ;; A collapsed node keeps its children (oof).
      (collapsed? object) db

      :else
      (if-let [t (first (filter #(and (= (:item-id object) (get-in % [:data :parent-object-id]))
                                      (not (:deleted %)) (= side (style-of % :side)))
                                (sort-by #(get-in % [:data :order]) vindex/compare-keys (vals items))))]
        (go-to db vk t)
        db))))

(defn select-parent
  "Selects `object`'s parent node, leaving text editing. Original: lof."
  [db vk object]
  (if-let [parent (get-in db [:items (:file-id vk) :woc :items (get-in object [:data :parent-object-id])])]
    (if (= :mindmap (get-in parent [:data :object-type]))
      (-> (go-to db vk parent) (input/unset-input-object-id))
      db)
    db))

(flow/reg-event ::select-parent (fn [db vk id] (select-parent db vk (get-in db [:items (:file-id vk) :woc :items id]))))

(defn set-layout
  "Sets root `id`'s layout (:horizontal or :vertical); the map lays itself
  out again as its nodes follow. Original: dof."
  [db id layout]
  (if-let [o (items/get-item db id)]
    (-> (upd/update-object db (assoc-in o [:data :style :layout] layout))
        (undo/reg-checkpoint))
    db))

(flow/reg-event ::set-layout set-layout)

(flow/reg-sub ::every-selected-collapsed?
              (fn [db vk] (every? collapsed? (flow/sub db :board.selection.state/selected-objects vk))))

(defn toggle-collapse-selected!
  "Collapses the selected nodes, or expands them when all of them are
  collapsed. Original: J0g's toggle (through B5)."
  [vk]
  (let [db @flow/app-db
        os (filter #(= :mindmap (get-in % [:data :object-type]))
                   (flow/sub db :board.selection.state/selected-objects vk))
        value (if (every? collapsed? os) nil true)]
    (doseq [o os]
      (flow/dispatch :board.object.state.upd/update-object-attrs (:item-id o) [:data :style :collapsed?] value))
    (flow/dispatch ::undo/reg-checkpoint)))

;; Expanding takes the flag off the node's style (qof through lFc), so a nil
;; left by the bar's toggle doesn't stay.
(hooks/add-hook :board.object.state.upd/did-modify-object-hook ::expand
                (fn [db object _before]
                  (let [style (get-in object [:data :style])]
                    (if (and (= :mindmap (get-in object [:data :object-type]))
                             (contains? style :collapsed?) (not (:collapsed? style)))
                      (upd/update-object db (update-in object [:data :style] dissoc :collapsed?))
                      db))))
