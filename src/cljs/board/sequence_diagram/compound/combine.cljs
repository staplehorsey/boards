(ns board.sequence-diagram.compound.combine
  "Combining actors and the connectors between them into one sequence diagram
  object, and splitting a diagram back into them; and the tool that places a
  new diagram. Original: board.sequence-diagram.compound.combine (HHg, JHg,
  AHg, DHg, EHg; main.js:307172-307260), .split (eEh, fEh; main.js:331865)
  and .tool (g1h; main.js:342964).
  The comments on the actors and connectors are not carried over to the
  diagram's parts (FHg, bEh): a part has no comments here."
  (:require [board.connector.model :as connector]
            [board.group.state :as group]
            [board.object.state.add :as object-add]
            [board.object.state.del :as del]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
            [board.sequence-diagram.compound :as compound]
            [board.sequence-diagram.diagram :as diagram]
            [board.sequence-diagram.model :as model]
            [board.undo.state :as undo]
            [geom.rect :as rect]
            [items.state :as items]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow :refer [<sub]]
            [workspace.state.get]))

(defn actor? [object] (= :sd-actor (get-in object [:data :object-type])))

(defn feature-enabled?
  "Whether the workspace has sequence diagram objects (a workspace feature,
  :sequence-diagram-objects)."
  []
  (<sub :workspace.state.get/feature? :sequence-diagram-objects))

;; ---------------------------------------------------------------------------
;; Combining. Original: DHg, HHg, JHg.

(defn- indexed
  "`items` (maps with an :identifier) as the map the diagram keeps, each with
  an :order in turn. Original: E6e (AOb)."
  [items]
  (second (reduce (fn [[prev out] item]
                    (let [order (or (:order item) (vindex/key-between prev nil))]
                      [order (assoc out (:identifier item) (assoc item :order order))]))
                  [nil {}] items)))

(defn participant-of
  "The participant an actor stands for. Original: j6e."
  [actor id]
  (let [color (get-in actor [:data :style :color])
        style (cond-> {}
                (and color (not= :whimsy-blue color)) (assoc :color color)
                (= :fill (get-in actor [:data :style :deco])) (assoc :deco :fill))]
    (cond-> {:identifier id :content (get-in actor [:data :content])}
      (seq style) (assoc :style style))))

(defn event-of
  "The event a connector between actors stands for; `ids` maps the actors' ids
  to their participants'. Original: m6e."
  [connector id ids]
  (let [{:keys [from-id to-id to-endpoint from-endpoint style content]} (:data connector)
        {:keys [deco color bg-deco]} style
        defaults diagram/default-event-style
        style (cond-> {}
                (= :dashes deco) (assoc :deco :dashes)
                (= :none to-endpoint) (assoc :head :none)
                (and from-endpoint (not= :none from-endpoint)) (assoc :tail from-endpoint)
                (and color (not= color (:color defaults))) (assoc :color color)
                (and bg-deco (not= bg-deco (:bg-deco defaults))) (assoc :bg-deco bg-deco))]
    (cond-> {:identifier id :from (get ids from-id) :to (get ids to-id) :content content}
      (seq style) (assoc :style style))))

(defn- connectors-of
  "The connectors of board `file-id` attached to any of `actor-ids`."
  [db file-id actor-ids]
  (->> (vals (get-in db [:items file-id :woc :items]))
       (filter #(and (not (:deleted %)) (= :connector (get-in % [:data :object-type]))
                     (or (actor-ids (get-in % [:data :from-id])) (actor-ids (get-in % [:data :to-id])))))))

(defn can-combine?
  "Whether the selection holds two or more actors and the feature is on.
  Original: JHg."
  [selected-objects feature-enabled?]
  (boolean (and feature-enabled? (>= (count (filter actor? selected-objects)) 2))))

(flow/reg-sub ::can-combine-as-sd?
              (fn [selected vk] (can-combine? selected (flow/sub @flow/app-db :workspace.state.get/feature? :sequence-diagram-objects)))
              (fn [vk] [:board.selection.state/selected-objects vk]))

(defn combine-selected
  "Replaces the selected actors, and the connectors among them, with one
  sequence diagram object where they were; connectors from them to other
  objects join the diagram. Original: HHg."
  [db vk]
  (let [selected (flow/sub db :board.selection.state/selected-objects vk)
        actors (filter actor? selected)]
    (if (< (count actors) 2)
      db
      (let [file-id (:file-id vk)
            actor-ids (set (map :item-id actors))
            attached (connectors-of db file-id actor-ids)
            internal (filter #(and (actor-ids (get-in % [:data :from-id])) (actor-ids (get-in % [:data :to-id]))) attached)
            external (remove (set internal) attached)
            sorted-actors (sort-by #(get-in % [:data :rect :x]) actors)
            sorted-events (sort-by #(get-in % [:data :from-rel :dy] 0) internal)
            actor-map (into {} (map (fn [a] [(:item-id a) (random-uuid)])) sorted-actors)
            event-map (into {} (map (fn [c] [(:item-id c) (random-uuid)])) sorted-events)
            participants (mapv #(participant-of % (get actor-map (:item-id %))) sorted-actors)
            events (mapv #(event-of % (get event-map (:item-id %)) actor-map) sorted-events)
            font-size (get-in (first actors) [:data :style :font-size])
            diagram {:participants (indexed participants) :events (indexed events)}
            id (random-uuid)
            ;; Laid out, then placed so the first participant is where the leftmost actor was.
            object (-> {:item-id id :parent-id file-id :item-type :object
                        :data {:object-type :sequence-diagram :diagram diagram
                               :rect {:x 0 :y 0 :width 0 :height 0}}}
                       (cond-> font-size (assoc-in [:data :style :font-size] font-size)))
            ctx (placeholder/render-context db file-id)
            laid (compound/render-compound object ctx)
            full (rect/bounding-rect (map #(get-in % [:data :rect]) actors))
            first-actor-rect (compound/part-rect laid (:identifier (first participants)))
            object (-> laid
                       (update-in [:data :rect] #(assoc % :x (+ (:x %) (- (:x full) (:x first-actor-rect)))
                                                        :y (+ (:y %) (- (:y full) (:y first-actor-rect))))))
            object (compound/render-compound object ctx)
            parent (group/calc-parent-id (get-in db [:items file-id :woc :items]) object)
            object (cond-> object parent (assoc-in [:data :parent-object-id] parent))
            reattach (fn [c]
                       (cond-> c
                         (actor-ids (get-in c [:data :from-id])) (-> (assoc-in [:data :from-id] id)
                                                                     (update :data dissoc :from-rel :from-object-type)
                                                                     (assoc-in [:data :from-object-type] :sequence-diagram))
                         (actor-ids (get-in c [:data :to-id])) (-> (assoc-in [:data :to-id] id)
                                                                   (update :data dissoc :to-rel :to-object-type)
                                                                   (assoc-in [:data :to-object-type] :sequence-diagram))))
            before (selection/selected-object-ids db vk)
            db (object-add/add-object db object)
            db (reduce (fn [db c] (upd/update-object db (connector/route (reattach c)
                                                                         (get-in db [:items file-id :woc :items (get-in (reattach c) [:data :from-id])])
                                                                         (get-in db [:items file-id :woc :items (get-in (reattach c) [:data :to-id])])
                                                                         (flow/sub db :theme.state/theme file-id) nil)))
                       db external)
            db (del/delete-objects db (concat actors internal))]
        (-> db
            (selection/set-selected-object-ids vk #{id})
            (undo/reg-checkpoint :selected-object-ids before :operation :undo/combine))))))

(flow/reg-event ::combine-selected-as-sd combine-selected)

;; ---------------------------------------------------------------------------
;; Splitting. Original: eEh, fEh.

(defn split-selected
  "Replaces the selected sequence diagram with the actors and connectors it
  is drawn as, where they are drawn, selected. Original: eEh."
  [db vk]
  (let [id (first (selection/selected-object-ids db vk))
        object (items/get-item db id)]
    (if-not (= :sequence-diagram (get-in object [:data :object-type]))
      db
      (let [file-id (:file-id vk)
            parent (get-in object [:data :parent-object-id])
            ctx (placeholder/render-context db file-id)
            {:keys [actors connectors]} (compound/build object ctx)
            ids (into {} (map (fn [k] [k (random-uuid)])) (concat (keys actors) (keys connectors)))
            place (fn [o] (cond-> (-> o (assoc :item-id (get ids (:item-id o)) :parent-id file-id)
                                      (update :data dissoc :order))
                            parent (assoc-in [:data :parent-object-id] parent)))
            new-actors (mapv #(place (get actors (:identifier %))) (diagram/participants object))
            actor-by-old (into {} (map (fn [[k a]] [k (place a)])) actors)
            new-connectors (mapv (fn [e]
                                   (let [c (get connectors (:identifier e))]
                                     (-> (place c)
                                         (assoc-in [:data :from-id] (get ids (get-in c [:data :from-id])))
                                         (assoc-in [:data :to-id] (get ids (get-in c [:data :to-id]))))))
                                 (diagram/events object))
            lookup (into {} (map (fn [a] [(:item-id a) a])) new-actors)
            theme (flow/sub db :theme.state/theme file-id)
            new-connectors (mapv #(connector/reroute % lookup theme nil) new-connectors)
            before (selection/selected-object-ids db vk)
            all (concat new-actors new-connectors)
            db (del/delete-objects db [object])
            db (reduce object-add/add-object db all)]
        (-> db
            (selection/set-selected-object-ids vk (set (map :item-id all)))
            (undo/reg-checkpoint :selected-object-ids before :operation :undo/split))))))

(flow/reg-event ::split-selected split-selected)
