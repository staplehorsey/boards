(ns board.layout.state
  "Laying out objects and their connectors in layers (ELK's layered
  algorithm): the Layout buttons, the commands and shift-alt-v / shift-alt-h.
  Original: board.layout.state (b6e :layout-objects, c6e
  :layout-selected-objects; main.js:268403-268425, z0e at 266444).
  The containers' labels are measured at the default text size (i_e: the
  theme's default style, j_e), and position hints (use-position-hints?, E_f)
  and snap-to-grid (f0f) are not used: b6e passes neither (only the Mermaid and
  AI flowcharts do, and they size nodes from their own text, m_e)."
  (:require [board.connector.model :as connector]
            [board.layout.model :as model]
            [board.object.model :as object-model]
            [board.object.model.move :as move-model]
            [board.object.render :as render]
            [board.object.state.move :as move]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [geom.rect :as rect]
            [theme.state]
            [uni.flow :as flow]))

(def ^:private layout-types
  "The kinds of object the Layout buttons and commands work on. Original: dJg."
  #{:text :simple-note :attachment :link :connector :shape :icon})

(defn layout-disabled?
  "Whether laying out `objects` is out: only these kinds of object, and at
  least two connectors among them, are laid out. Original: J0h / fJg."
  [objects]
  (not (and (every? (comp layout-types #(get-in % [:data :object-type])) objects)
            (>= (count (filter model/connector? objects)) 2))))

(defn- live-items [db file-id]
  (remove :deleted (vals (get-in db [:items file-id :woc :items]))))

(defn subject
  "The objects `ids` lay out: them and what lies in them, with the
  connectors between those. Original: $5e (P_e)."
  [db file-id ids]
  (let [items (get-in db [:items file-id :woc :items])
        closure (into (set (filter #(and (items %) (not (:deleted (items %)))) ids))
                      (move/descendant-ids db file-id ids))
        links (keep (fn [c]
                      (let [{:keys [from-id to-id]} (:data c)]
                        (when (and (model/connector? c) (closure from-id) (closure to-id)) (:item-id c))))
                    (live-items db file-id))]
    (keep items (into closure links))))

(defn- normalized
  "Original: Sq (floor the position, ceil the size)."
  [{:keys [x y width height]}]
  {:x (js/Math.floor x) :y (js/Math.floor y) :width (js/Math.ceil width) :height (js/Math.ceil height)})

(defn- placed
  "`object` at `r`, rendered again if its size changed. Original: x0e's tx."
  [db object r]
  (let [old (get-in object [:data :rect])
        r (if (= :icon (get-in object [:data :object-type]))
            (assoc r :width (:width old) :height (:height old))
            r)
        r (normalized r)]
    (cond (= r (select-keys old [:x :y :width :height])) object
          ;; A moved object keeps its outline path (a cylinder's, a brace's) only by being drawn again.
          (and (= (:width r) (:width old)) (= (:height r) (:height old)) (not (get-in object [:data :outline-path])))
          (move-model/translate-object object {:x (- (:x r) (:x old)) :y (- (:y r) (:y old))})
          :else (-> object
                    (assoc-in [:data :rect] (merge old r))
                    (render/render-object (placeholder/render-context db (:parent-id object)))))))

(defn layout-objects
  "Lays out objects `ids` (and what lies in them) of the board in layers,
  flowing `direction` (:orientation/td, /bt, /lr, /rl; the flow most arrows
  follow when nil), around where they were, or around `center` when given, the positions on a grid of `snap` when given.
  `tweak` (a fn of the graph) can change what ELK is given first (the Mermaid
  import sizes its labels and orders its nodes its own way, M4f). Original: b6e."
  [db file-id ids direction & {:keys [center tweak snap]}]
  (let [objects (filter #(or (model/connector? %) (get-in % [:data :rect])) (subject db file-id ids))
        nodes (remove model/connector? objects)
        direction (or direction
                      (let [ids (set (map :item-id objects))
                            top (remove #(ids (get-in % [:data :parent-object-id])) objects)]
                        (model/direction-of (remove model/connector? top) (filter model/connector? top))))
        center (or center
                   (some-> (rect/bounding-rect (keep object-model/full-rect objects))
                           (as-> r {:x (+ (:x r) (/ (:width r) 2)) :y (+ (:y r) (/ (:height r) 2))})))
        graph (when center (cond-> (model/build-graph objects direction) tweak tweak))
        laid (when graph (try (model/layout graph center :snap snap)
                              (catch :default e (js/console.warn "Auto-layout failed" e) nil)))]
    (if-not laid
      db
      (let [items (get-in db [:items file-id :woc :items])
            by-name (into {} (map (juxt :id identity)) (model/flatten-nodes laid))
            db (reduce (fn [db {:keys [object] :as node}]
                         (let [moved (placed db object (select-keys node [:x :y :width :height]))]
                           (if (= moved object) db (upd/update-object db moved))))
                       db (vals by-name))
            theme (flow/sub db :theme.state/theme file-id)
            lookup #(get-in db [:items file-id :woc :items %])
            names (into {} (map (juxt :item-id model/node-name)) nodes)
            ;; The connectors the edges came from, by their key. Original: j0e.
            described (keep (fn [c] (when-let [d (model/edge-desc c names)] [c d]))
                            (filter model/connector? objects))
            keyed (zipmap (map :key (model/edge-key (map second described))) (map first described))
            edges (model/edge-key (model/flatten-edges laid))
            db (reduce (fn [db {:keys [key from to] :as edge}]
                         (if-let [c (keyed key)]
                           (let [from-node (by-name from) to-node (by-name to)
                                 from-object (lookup (:item-id (:object from-node)))
                                 to-object (lookup (:item-id (:object to-node)))
                                 keep-end (fn [object rel other]
                                            (and object rel
                                                 (not (connector/trim-at? object other rel))))
                                 routed (model/lay-out-connector
                                         c (get-in from-object [:data :rect]) (get-in to-object [:data :rect]) edge
                                         (keep-end from-object (get-in c [:data :from-rel]) to-object)
                                         (keep-end to-object (get-in c [:data :to-rel]) from-object))
                                 lookup' #(get-in db [:items file-id :woc :items %])]
                             (upd/update-object db (connector/reroute routed lookup' theme)))
                           db))
                       db edges)
            ;; Connectors to objects outside the layout follow what moved.
            laid-ids (set (map :item-id objects))
            lookup #(get-in db [:items file-id :woc :items %])
            moved-ids (set (map (comp :item-id :object) (vals by-name)))
            db (reduce (fn [db c]
                         (if (and (not (laid-ids (:item-id c)))
                                  (some #(connector/attached? c %) moved-ids))
                           (upd/update-object db (connector/reroute c lookup theme))
                           db))
                       db (filter model/connector? (live-items db file-id)))]
        (if (identical? items (get-in db [:items file-id :woc :items]))
          db
          (undo/reg-checkpoint db :operation :undo/auto-layout))))))

(flow/reg-event ::layout-objects layout-objects)

(defn layout-selected-objects
  "Lays out the selected objects flowing `direction`. Original: c6e (it takes
  the file; the selection here is the viewport's)."
  [db vk direction]
  (let [ids (flow/sub db ::selection/selected-object-ids vk)]
    (if (seq ids) (layout-objects db (:file-id vk) ids direction) db)))

(flow/reg-event ::layout-selected-objects layout-selected-objects)
