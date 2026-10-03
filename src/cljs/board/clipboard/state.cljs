(ns board.clipboard.state
  "Copying objects within a board. Original: board.clipboard.state
  (duplicate-selected-objects ymf, paste-objects Vlf/Slf; main.js:270458-270850).
  TODO(port): the system clipboard (copy, cut, paste, paste-as), pasting
  between boards and from outside, theme color remapping, attachment
  limits, frames and groups taking the copies (target-parent-id), placing
  copies that would land out of view (g6f), the duplication step of a
  repeated duplicate (duplication-prev-bounds), connectors copied with only
  one end copied."
  (:require [board.connector.model :as connector]
            [board.object.state.add :as object-add]
            [board.object.state.upd :as upd]
            [board.object.state.move :as move]
            [board.selection.state :as selection]
            [board.undo.state :as undo]
            [theme.state]
            [uni.flow :as flow]))

(def ^:private duplicate-step
  "How far a copy lands from its object. Original: Rlf."
  {:x 24 :y 24})

(defn- copy-object
  "`object` with a new id (its blocks keep theirs), moved by `delta`, on top."
  [object ids delta]
  (-> object
      (assoc :item-id (ids (:item-id object)))
      (dissoc :created :deleted)
      ;; Copies go on top.
      (update :data dissoc :order)
      (update-in [:data :rect] #(-> % (update :x + (:x delta)) (update :y + (:y delta))))
      (cond-> (get-in object [:data :parent-object-id])
        (update-in [:data :parent-object-id] #(get ids % %)))
      ;; A copied connector joins the copies of what it joined (if copied).
      (cond-> (get-in object [:data :from-id]) (update-in [:data :from-id] #(get ids % %)))
      (cond-> (get-in object [:data :to-id]) (update-in [:data :to-id] #(get ids % %)))))

(defn- reroute-copies
  "Routes the copied connectors between the copies."
  [db file-id copies]
  (let [theme (flow/sub db :theme.state/theme file-id)
        lookup #(get-in db [:items file-id :woc :items %])]
    (reduce (fn [db c]
              (if (= :connector (get-in c [:data :object-type]))
                (upd/update-object db (connector/reroute (lookup (:item-id c)) lookup theme))
                db))
            db copies)))

(defn- copyable-objects
  "The selected objects that can be copied. Original: copyable-objects (wlf)."
  [db vk]
  (filter #(and % (not (:deleted %)) (get-in % [:data :rect]))
          (flow/sub db ::selection/selected-objects vk)))

(defn- with-nested
  "`top` and the objects nested (at any depth) in them."
  [db file-id top]
  (concat top (keep #(get-in db [:items file-id :woc :items %])
                    (move/descendant-ids db file-id (map :item-id top)))))

(defn duplicate-selected-objects
  "Copies the selected objects a step down and right, and selects the
  copies. Original: ymf."
  [db vk]
  (let [top (copyable-objects db vk)
        objects (with-nested db (:file-id vk) top)]
    (if (seq top)
      (let [ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            copies (map #(copy-object % ids duplicate-step) objects)
            db (-> (reduce object-add/add-object (selection/unselect-objects db vk) copies)
                   (reroute-copies (:file-id vk) copies))]
        ;; Undo goes back to the objects selected before.
        ;; TODO(port): scrolling the copies into view (E0c).
        (-> (selection/set-selected-object-ids db vk (set (map (comp ids :item-id) top)))
            (undo/reg-checkpoint :operation :undo/duplicate :selected-object-ids (set (map :item-id top)))))
      db)))

(flow/reg-event ::duplicate-selected-objects duplicate-selected-objects)

(defn duplicate-for-move
  "Copies the selected objects (and what is nested in them) where they are
  and selects the copies, to be dragged away. Original: I9e from an
  alt-drag or the Duplicate button. Like the original, a connector between
  copied objects is copied only when it is selected too (scenario 55)."
  [db vk]
  (let [top (copyable-objects db vk)
        file-id (:file-id vk)
        objects (with-nested db file-id top)]
    (if (seq top)
      (let [ids (into {} (map (fn [o] [(:item-id o) (random-uuid)])) objects)
            copies (map #(copy-object % ids {:x 0 :y 0}) objects)
            db (-> (reduce object-add/add-object db copies)
                   (reroute-copies file-id copies))]
        (selection/set-selected-object-ids db vk (set (map (comp ids :item-id) top))))
      db)))
