(ns folder.multiselect.state
  "Items selected with the checkboxes of a folder page, per pane. Original:
  folder.multiselect.state (main.js:246596-246700, 463506-463562)."
  (:require [app.api]
            [app.pane.state :as pane]
            [items.state :as items]
            [items.state.ops :as ops]
            [items.state.ops.copy :as copy]
            [items.state.tree]
            [uni.flow :as flow]))

(flow/reg-sub ::root ::root (fn [pane-id] [::pane/pane-state pane-id]))

(defn update-root
  "Original: Yze."
  [db pane-id f & args]
  (pane/update-pane-state db pane-id update ::root #(apply f % args)))

(flow/reg-event ::update-root update-root)

(flow/reg-sub ::selected-item-ids :selected-item-ids (fn [pane-id] [::root pane-id]))
(flow/reg-sub ::multiselect? (fn [ids _] (boolean (seq ids))) (fn [pane-id] [::selected-item-ids pane-id]))
(flow/reg-sub ::show-multiselect-banner?
              (fn [{:keys [logged-in? multiselect?]}] (and logged-in? multiselect?))
              (fn [pane-id] {:logged-in? [:app.api/logged-in?] :multiselect? [::multiselect? pane-id]}))
;; The original leaves out the template library's defaults file
;; (:library.state/defaults-file-id), which the local library doesn't have.
(flow/reg-sub ::all-selectable-item-ids (fn [item-ids _] item-ids)
              (fn [parent-id] [:items.state.tree/ordered-child-ids parent-id]))
(flow/reg-sub ::selected-item? (fn [ids item-id _] (contains? ids item-id)) (fn [_ pane-id] [::selected-item-ids pane-id]))
(flow/reg-sub ::all-items-selected?
              (fn [{:keys [selected-item-ids all-file-ids]}] (= (count selected-item-ids) (count all-file-ids)))
              (fn [parent-id pane-id] {:selected-item-ids [::selected-item-ids pane-id]
                                       :all-file-ids [::all-selectable-item-ids parent-id]}))

(defn- set-anchor
  "Original: bAe."
  [db item-id pane-id]
  (update-root db pane-id assoc :anchor-id item-id :focus-id item-id
               :range-base-selected-item-ids (flow/sub db ::selected-item-ids pane-id)))

(defn select-item
  "Original: cAe."
  [db item-id pane-id]
  (-> (update-root db pane-id update :selected-item-ids (fnil conj #{}) item-id)
      (set-anchor item-id pane-id)))

(flow/reg-event ::select-item select-item)

(defn deselect-item
  "Original: dAe."
  [db item-id pane-id]
  (-> (update-root db pane-id update :selected-item-ids #(disj (or % #{}) item-id))
      (set-anchor item-id pane-id)))

(flow/reg-event ::deselect-item deselect-item)

(defn toggle-item-selection
  "Original: eAe."
  [db item-id pane-id]
  (if (flow/sub db ::selected-item? item-id pane-id)
    (deselect-item db item-id pane-id)
    (select-item db item-id pane-id)))

(flow/reg-event ::toggle-item-selection toggle-item-selection)

(defn set-selected-item-ids
  "Original: fAe."
  [db item-ids pane-id]
  (-> (update-root db pane-id assoc :selected-item-ids (set item-ids))
      (set-anchor (first item-ids) pane-id)))

(flow/reg-event ::set-selected-item-ids set-selected-item-ids)

(defn select-all
  "Original: gAe."
  [db parent-id pane-id]
  (set-selected-item-ids db (flow/sub db ::all-selectable-item-ids parent-id) pane-id))

(flow/reg-event ::select-all select-all)

(defn- ids-between
  "The ids from `a` to `b` in `sibling-ids` order, both included. Original:
  lOb over a vindex of the siblings."
  [sibling-ids a b]
  (let [ids (vec sibling-ids)
        i (.indexOf ids a)
        j (.indexOf ids b)]
    (when (and (>= i 0) (>= j 0))
      (subvec ids (min i j) (inc (max i j))))))

(defn select-through
  "Shift-click: selects (or, from an unselected anchor, deselects) the range
  from the anchor to `item-id`. Original: hAe."
  [db item-id sibling-ids pane-id]
  (let [siblings (set sibling-ids)
        {:keys [anchor-id range-base-selected-item-ids]} (flow/sub db ::root pane-id)]
    (if (and (siblings anchor-id) (siblings item-id))
      (let [range (ids-between sibling-ids anchor-id item-id)
            base (or range-base-selected-item-ids (flow/sub db ::selected-item-ids pane-id) #{})
            selected (if (contains? base anchor-id) (into base range) (apply disj base range))]
        (-> (update-root db pane-id assoc :selected-item-ids selected)
            (update-root pane-id assoc :focus-id item-id)))
      (select-item db item-id pane-id))))

(flow/reg-event ::select-through select-through)

(defn clear-selection
  "Original: lY."
  [db pane-id]
  (update-root db pane-id dissoc :selected-item-ids :anchor-id :focus-id :range-base-selected-item-ids))

(flow/reg-event ::clear-selection clear-selection)

(flow/reg-sub ::folder-selected?
              (fn [db parent-id pane-id]
                (let [children (items/children db parent-id)]
                  (boolean (some #(= :folder (:item-type (get children %))) (flow/sub db ::selected-item-ids pane-id))))))

(flow/reg-sub ::selected-items-readwrite?
              (fn [db pane-id]
                (every? #(= :readwrite (:access (items/get-item db %))) (flow/sub db ::selected-item-ids pane-id))))

(flow/reg-sub ::can-delete?
              (fn [{:keys [multiselect? selected-items-readwrite?]}] (and multiselect? selected-items-readwrite?))
              (fn [pane-id] {:multiselect? [::multiselect? pane-id]
                             :selected-items-readwrite? [::selected-items-readwrite? pane-id]}))

(defn delete-selected-items
  "Moves the selected items to the Trash. Original: pAe."
  [db _parent-id pane-id]
  (if-let [ids (seq (flow/sub db ::selected-item-ids pane-id))]
    (clear-selection (reduce (fn [db id] (ops/remove-item db (items/get-item db id))) db ids) pane-id)
    db))

(flow/reg-event ::delete-selected-items delete-selected-items)

(defn copy-multiselected-items
  "Copies the selected items into `parent-id`. Original: nAe."
  [db _workspace parent-id pane-id]
  (if-let [ids (seq (flow/sub db ::selected-item-ids pane-id))]
    (clear-selection (reduce (fn [db id]
                               (if-let [item (items/get-item db id)]
                                 (copy/copy-item db item parent-id)
                                 db))
                             db ids)
                     pane-id)
    db))

(flow/reg-event ::copy-multiselected-items copy-multiselected-items)
