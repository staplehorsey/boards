(ns board.flowchart.tools.state
  "The shape tool. Original: A3 and the :shape pri-tool (main.js:479468-479500)."
  (:require [account.userevent.state]
            [board.toolbar.mode.state]
            [board.flowchart.shape.model :as shape-model]
            [board.movable.state.add :as add]
            [board.object.state.default-style :as default-style]
            [board.placeholder.state :as placeholder]
            [board.tool.state :as tool]
            [items.state.select :as select]
            [uni.flow :as flow]))

(flow/reg-sub ::user-selected-shape-type ::selected-shape-type)
(flow/reg-sub ::selected-shape-type (fn [db] (or (::selected-shape-type db) :rect)))

;; Icon rects, in a 38px box (scaled to the icon's size).
(def ^:private default-icon-rect {:x 8 :y 8 :width 22 :height 22})
(def ^:private wide-icon-rect {:x 6 :y 10 :width 26 :height 18})
(def ^:private tall-icon-rect {:x 6 :y 8 :width 26 :height 22})

(def shape-tools
  "Every shape type in picker order, with its tool info. Original: H0h."
  (map-indexed
   (fn [i [t info]] [t (merge {:order i :icon-rect default-icon-rect} info)])
   [[:rect {:tooltip "Rectangle" :shortcut ["R"] :icon :obj-rectangle-outline-20 :icon-rect wide-icon-rect}]
    [:pill {:tooltip "Pill" :shortcut ["U"] :icon :obj-rounded-rectangle-outline-20 :icon-rect wide-icon-rect}]
    [:ellipse {:tooltip "Oval" :shortcut ["O"] :icon :obj-circle-outline-20}]
    [:diamond {:tooltip "Diamond" :icon :obj-diamond-20 :icon-rect tall-icon-rect}]
    [:parallelogram {:tooltip "Parallelogram" :hide-category? true :icon-rect wide-icon-rect
                     :icon :obj-parallelogram-20 :rotatable? true :shortcut ["P"]}]
    [:flipped-parallelogram {:tooltip "Flipped parallelogram" :icon-rect wide-icon-rect :hide-category? true
                             :icon :obj-parallelogram-flipped-20 :rotatable? true}]
    [:trapezoid {:tooltip "Trapezoid" :shortcut nil :icon :obj-trapezoid-20 :icon-rect wide-icon-rect :rotatable? true}]
    [:triangle {:tooltip "Triangle" :shortcut ["G"] :icon :obj-triangle-20 :icon-rect tall-icon-rect :rotatable? true}]
    [:hexagon {:tooltip "Hexagon" :shortcut ["F"] :icon :obj-hexagon-20 :rotatable? true}]
    [:cylinder {:tooltip "Cylinder" :shortcut ["Y"] :icon :obj-cylinder-20 :rotatable? true}]
    [:sd-actor {:tooltip "Sequence diagram actor" :icon :obj-actor-20 :hide-category? true :special? true
                :sec-tool :sd-actor-add}]
    [:code {:tooltip "Code" :icon :text-code-20 :special? true :sec-tool :code-add}]
    [:annotation {:tooltip "Annotation" :shortcut ["A"] :shortcut-mode #{:wireframe :flowchart :board}
                  :icon :obj-annotation-20 :special? true :sec-tool :w-annotation-add}]
    [:divider {:tooltip "Line" :shortcut ["L"] :shortcut-mode #{:wireframe :flowchart :board}
               :icon :divider-solid-20 :special? true :sec-tool :w-divider-add :tags ["divider"]}]
    [:cross {:tooltip "Cross" :icon :obj-cross-20 :special? true :sec-tool :w-cross-add :tags ["cross" "x"]}]
    [:left-brace {:tooltip "Bracket" :shortcut ["B"] :icon :obj-bracket-20 :rotatable? true}]
    [:cloud {:tooltip "Cloud" :shortcut ["J"] :icon :obj-cloud-20}]
    [:star {:tooltip "Star" :shortcut ["V"] :icon :obj-explosion-20}]
    [:table {:tooltip "Table" :shortcut ["E"] :icon :obj-table-20 :special? true :add-menu? false
             :sec-tool :table-add}]]))

(def tool-info "Shape type → tool info. Original: v2f." (into {} shape-tools))

(defn rotatable? "Original: x2f." [shape-type] (boolean (get-in tool-info [shape-type :rotatable?])))

(defmethod tool/pri-tool :shape [[_ shape-type :as k]]
  (assoc (get tool-info shape-type) :key k :type :shape :shape-type shape-type :cursor add/crosshair-cursor
         :no-object-select? true))

;; Lines are wireframe dividers: their tool places one (the shape type's
;; :sec-tool).
;; A cross is a wireframe object of its own too.
(defmethod tool/pri-tool :w-cross-add [k]
  {:key k :type :w-cross :icon :obj-cross-20 :tooltip "Cross" :cursor add/crosshair-cursor
   :no-object-select? true})

(defmethod tool/pri-tool :w-divider-add [k]
  {:key k :type :w-divider :icon :divider-solid-20 :tooltip "Line" :cursor add/crosshair-cursor
   :no-object-select? true})

;; Annotations likewise: the tool places one, with its arrow at the pointer.
;; And tables.
(defmethod tool/pri-tool :table-add [k]
  {:key k :type :fresh-table :icon :obj-table-20 :tooltip "Table" :cursor add/crosshair-cursor
   :no-object-select? true})

(defmethod tool/pri-tool :w-annotation-add [k]
  {:key k :type :w-annotation :icon :obj-annotation-20 :tooltip "Annotation" :cursor add/crosshair-cursor
   :no-object-select? true})

;; Original: B2f, the saved default style of a shape type's objects.
(flow/reg-sub ::saved-default-style
              (fn [db shape-type]
                (let [object-type (case shape-type
                                    :annotation :w-annotation
                                    :divider :w-divider
                                    :cross :w-cross
                                    :code :code
                                    :shape)
                      object {:data (cond-> {:object-type object-type}
                                      (= :shape object-type) (assoc :shape-type shape-type))}]
                  (flow/sub db ::default-style/get-saved-default-style object (select/item-id db)))))

(flow/reg-sub ::shape-angle
              ;; Original: C2f, the angle the shape's tool was turned to.
              (fn [db shape-type]
                (or (when (rotatable? shape-type)
                      (:angle (flow/sub db ::saved-default-style shape-type)))
                    0)))

;; Picking the active tool of a rotatable shape again turns it a quarter turn
;; and saves that as the shape's default style, so new shapes come turned.
;; The original also records a :toolbar-item-select usage event (AC); the
;; local app sends usage events nowhere.
(flow/reg-event ::select-shape-tool
                (fn [db shape-type & {:as opts}]
                  (if-let [sec-tool (#{:w-divider-add :code-add :w-cross-add :w-annotation-add :table-add :sd-actor-add} (get-in tool-info [shape-type :sec-tool]))]
                    ;; A special shape is an object of its own, placed by its own tool.
                    (add/select-placement-tool db sec-tool opts)
                    (let [q (or shape-type (flow/sub db ::selected-shape-type))
                          turn? (and (= [:shape q] (:key (tool/active-pri-tool db))) (rotatable? q))
                          db (cond-> db shape-type (assoc ::selected-shape-type shape-type))
                          db (add/select-placement-tool db [:shape q]
                                                        (cond-> opts turn? (assoc :edit-object shape-model/rotate-angle-clockwise)))]
                      (if turn?
                        (default-style/save-default-style db [(placeholder/placeholder-object db)])
                        db)))))

;; Original: the :shape on-tool-unselect method (main.js:479531).
(defmethod tool/on-tool-unselect :shape [db _ {:keys [shortcut]}]
  (flow/dispatch :account.userevent.state/track :toolbar-submenu-abandon
                 {:name :flowchart-shapes-menu :context (flow/sub db :board.toolbar.mode.state/toolbar-mode)
                  :shortcut shortcut}))
