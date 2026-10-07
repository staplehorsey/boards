(ns board.wireframe.element.state
  "The wireframe components tool: picked alone it shows the components
  picker; picked with a component it places that. Original:
  :board.wireframe.element.state/select-element-tool (z3, main.js:469906) and
  the :element pri-tool (main.js:469995).
  Every listed component is placeable (see board.wireframe.element.objects,
  controls and decor, and board.table.state for the table), icons apart
  (board.wireframe.icon.state)."
  (:require [board.movable.state.add :as add]
            [board.tool.state :as tool]
            [board.wireframe.element.model :as model]
            [board.code.state]
            [board.table.state]
            [board.table.views]
            [board.wireframe.element.controls]
            [board.wireframe.element.decor]
            [board.wireframe.element.editor]
            [board.wireframe.element.objects]
            [clojure.string :as str]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :element [k]
  (if (sequential? k)
    (let [id (second k)
          {:keys [name icon]} (model/by-id id)]
      {:key k :type (model/placeable id) :element id :icon icon :tooltip name
       :cursor add/crosshair-cursor :no-object-select? true})
    {:key k :type :element :icon :obj-wireframe-objects-20 :tooltip "Components" :shortcut ["E"]}))

(flow/reg-sub ::search-query (fn [db _] (::search-query db)))

(flow/reg-sub ::filtered-elements
              ;; Original: tTf with filtered-elements: the components whose name has the search words.
              (fn [query _] (model/search query))
              [::search-query])

(flow/reg-sub ::focused-element (fn [db _] (::focused-element db)))

(defn set-search-query
  "Searching focuses the first component found. Original: u3m."
  [db query]
  (let [found (model/search query)]
    (-> (assoc db ::search-query query)
        (assoc ::focused-element (when-not (str/blank? query) (:id (first found)))))))
(flow/reg-event ::search set-search-query)

(defn move-focus
  "Moves the focus to the next or previous component found. Original: h2f."
  [db direction]
  (let [ids (mapv :id (model/search (::search-query db)))
        at (first (keep-indexed (fn [i id] (when (= id (::focused-element db)) i)) ids))
        i (if at (max 0 (min (dec (count ids)) (+ at (if (#{:up :left} direction) -1 1)))) 0)]
    (assoc db ::focused-element (get ids i))))
(flow/reg-event ::move-focus move-focus)

(defn select-element-tool
  "Picks the components tool; with an `element`, places that component.
  Original: the select-element-tool event."
  [db & {:keys [element shortcut]}]
  (if (and element (model/placeable element))
    ;; Picked from the keyboard it waits hidden for the pointer; picked from
    ;; the picker it shows at once. The new object is marked not visible
    ;; either way (z3 makes it so).
    (add/select-placement-tool db [:element element]
                               :visible? (nil? shortcut)
                               :edit-object (if (= :table element) identity #(assoc-in % [:data :visible?] false)))
    (-> (dissoc db ::search-query ::focused-element)
        (tool/select-pri-tool :element))))

(flow/reg-event ::select-element-tool select-element-tool)

(defn select-element
  "Picks a component to place, from the picker or a shortcut. Original:
  :board.wireframe.element.state/select-element."
  [db element & {:keys [shortcut]}]
  (select-element-tool db :element element :shortcut shortcut))

(flow/reg-event ::select-element select-element)

(flow/reg-event ::select-focused
                (fn [db]
                  (if-let [id (::focused-element db)]
                    (select-element db id)
                    db)))
