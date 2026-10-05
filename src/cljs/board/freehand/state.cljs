(ns board.freehand.state
  "The freehand drawing tool: each press-drag-release draws a stroke; the
  tool stays active until escape. Original: a6 and board.freehand.state
  (draw-start, draw-move, draw-finish; main.js:490290-490400).
  The pen, marker, eraser and lasso are secondary tools under the :freehand
  tool; the toolbar picks between them and sets the stroke's color and deco.
  The stroke, or the lasso's line, shows as an object while it is drawn.
  TODO(port): the eraser, shape detection, pressure."
  (:require ["/geom/unipath.js" :as unipath]
            [account.userevent.state :as userevent]
            [app.transit :as transit]
            [board.freehand.model :as model]
            [board.hover.state]
            [board.object.state.default-style :as default-style]
            [board.object.state.transient :as transient]
            [board.selection.state :as selection]
            [board.object.state.upd :as upd]
            [board.simple-note.state]
            [board.tool.state :as tool]
            [board.tool.views :as tool-views]
            [board.toolbar.mode.state]
            [board.undo.state :as undo]
            [board.viewport.state :as viewport]
            [theme.model.token :as token]
            [items.state]
            [items.state.select]
            [items.state.user-items :as user-items]
            [theme.state]
            [uni.core.vindex :as vindex]
            [uni.flow :as flow]))

(defmethod tool/pri-tool :freehand [k]
  {:key k :type :freehand :icon :pen-outline-20 :tooltip "Freehand drawing" :shortcut ["H"] :no-object-select? true})

;; Original: SUm, TUm, UUm, VUm.
(def ^:private cursors
  {:freehand/pen "url('/s/images/cursor-freehand-pen_f9521a8218c7b0cf81781c109ca52763.svg') 2 20, crosshair"
   :freehand/marker "url('/s/images/cursor-freehand-marker_3607715948f248f2bbc119efb08cfaf1.svg') 2 20, crosshair"
   :freehand/eraser "url('/s/images/cursor-freehand-eraser_c2ef31d43dd5a14812463e587a530a00.svg') 14 14, crosshair"
   :freehand/lasso "url('/s/images/cursor-freehand-lasso_e3ee50c8771b250b2dcb1a10b9c4c982.svg') 2 22, crosshair"})

(def drawing-tools "The kinds that draw strokes. Original: JPg." #{:freehand/pen :freehand/marker})

(flow/reg-sub ::root ::root)

(flow/reg-sub ::default-freehand-tool
              ;; Original: MPg.
              (fn [root] (or (:default-tool root) :freehand/pen))
              [::root])

(defn select-freehand-tool
  "Selects the freehand tool with `kind` (else the last pen or marker) as
  its secondary tool. Original: a6."
  [db & [kind {:keys [shortcut]}]]
  (let [kind (or kind (flow/sub db ::default-freehand-tool))]
    (cond-> (-> (tool/select-pri-tool db :freehand)
                (tool/select-sec-tool {:type kind :cursor (cursors kind)
                                       :no-object-select? (not= kind :freehand/lasso)})
                (userevent/track :toolbar-item-select
                                 {:name "freehand" :sub-name (name kind)
                                  :context (flow/sub db :board.toolbar.mode.state/toolbar-mode)
                                  :shortcut shortcut}))
      (drawing-tools kind) (assoc-in [::root :default-tool] kind))))

(flow/reg-event ::select-freehand-tool select-freehand-tool)

(flow/reg-sub ::show-stroke-picker?
              ;; Original: dPg.
              identity
              [:board.tool.state/active-sec-tool-type? :freehand/pen])

(flow/reg-sub ::show-color-picker?
              ;; Original: nPg.
              (fn [{:keys [pen? marker?]}] (or pen? marker?))
              {:pen? [:board.tool.state/active-sec-tool-type? :freehand/pen]
               :marker? [:board.tool.state/active-sec-tool-type? :freehand/marker]})

(flow/reg-sub ::saved-default-style
              ;; Original: cPg (the saved default style of strokes of `kind`).
              (fn [db kind]
                (let [file-id (flow/sub db :items.state.select/item-id)]
                  (when file-id
                    (flow/sub db :board.object.state.default-style/get-saved-default-style
                              {:data {:object-type :freehand :style {:type (keyword (name kind))}}} file-id)))))

(flow/reg-sub ::last-deco-choice
              ;; Original: fPg.
              (fn [root kind] (get-in root [kind :last-deco]))
              [::root])

(flow/reg-sub ::active-deco
              ;; Original: kPg.
              (fn [db kind]
                (or (flow/sub db ::last-deco-choice kind)
                    (get-in (flow/sub db ::saved-default-style kind) [:style :deco])
                    :outline)))

(flow/reg-event ::set-last-deco-choice
                ;; Original: gPg.
                (fn [db deco]
                  (assoc-in db [::root (flow/sub db :board.tool.state/active-sec-tool-type) :last-deco] deco)))

(flow/reg-sub ::available-colors
              ;; Original: qPg (the theme's picker colors, for the pen and marker).
              (fn [_ kind] (when (drawing-tools kind) board.simple-note.state/colors))
              [:theme.state/theme])

(flow/reg-sub ::last-color-choice
              ;; Original: uPg.
              (fn [woc kind] (get-in woc [kind :last-color]))
              (fn [_] [:items.state/parent-woc [:items.state.select/item-id]]))

(flow/reg-sub ::active-color
              ;; Original: yPg.
              (fn [db kind]
                (some (set (flow/sub db ::available-colors kind))
                      [(flow/sub db ::last-color-choice kind)
                       (get-in (flow/sub db ::saved-default-style kind) [:style :color])
                       (if (= :freehand/pen kind) :blue :yellow)])))

(flow/reg-sub ::active-css-color
              ;; Original: APg.
              (fn [db kind]
                (let [theme (flow/sub db :theme.state/theme (flow/sub db :items.state.select/item-id))]
                  (token/token->csscol :freehand-stroke (flow/sub db ::active-color kind) theme :light))))

(defn- update-board-woc [db f & args]
  (let [board-id (flow/sub db :items.state.select/item-id)]
    (apply update-in db [:items board-id :woc] f args)))

(flow/reg-event ::set-last-color-choice
                ;; Original: vPg.
                (fn [db color]
                  (update-board-woc db assoc-in [(flow/sub db :board.tool.state/active-sec-tool-type) :last-color] color)))

(flow/reg-sub ::detect-shapes?
              ;; Original: HPg.
              (fn [settings] (boolean (:freehand-detect-shapes settings)))
              [:items.state.user-items/settings-item-data])

(flow/reg-event ::set-detect-shapes
                ;; Original: IPg.
                (fn [db detect?] (user-items/update-settings-item db assoc :freehand-detect-shapes detect?)))

(def ^:private preview-id
  "The id of the stroke being drawn, which is shown as an object of its own
  until the pointer is released. Original: the :board.freehand.state/draw-path
  object (qN)."
  (uuid "00000000-0000-4000-8000-0000000f7e5c"))

(defn- stroke-data
  "Data of the stroke of the active pen or marker through `points`."
  [db file-id points]
  (let [sec-type (flow/sub db :board.tool.state/active-sec-tool-type)
        kind (if (= :freehand/marker sec-type) :marker :pen)]
    (model/stroke-object-data points kind (flow/sub db ::active-color sec-type)
                              (flow/sub db :theme.state/theme file-id)
                              (when (= :freehand/pen sec-type) (flow/sub db ::active-deco sec-type)))))

(defn- show-drawing
  "Shows what is drawn so far: the stroke, or the lasso's dashed line."
  [db file-id points]
  (if (< (count points) 2)
    db
    (let [index (get-in db [:items file-id :woc :object-index])
          lasso? (= :freehand/lasso (flow/sub db :board.tool.state/active-sec-tool-type))
          data (if lasso?
                 (model/lasso-object-data points (flow/sub db :theme.state/theme file-id))
                 (stroke-data db file-id points))]
      (transient/upsert db {:item-id preview-id :parent-id file-id :item-type :object
                            :data (assoc data :order (vindex/key-at-end (or index (vindex/empty-index))))}))))

(defn- hide-drawing [db file-id]
  (transient/remove-object db {:item-id preview-id :parent-id file-id}))

(defn draw-start
  "Original: draw-start."
  [db _vk pos]
  (assoc db ::drawing {:points [pos]}))

(defn draw-move
  "Original: draw-move."
  [db {:keys [file-id]} pos]
  (if (::drawing db)
    (let [db (update-in db [::drawing :points] conj pos)]
      (show-drawing db file-id (get-in db [::drawing :points])))
    db))

(defn draw-cancel
  "Drops what is being drawn (a second finger came down). Original: ZPg."
  [db {:keys [file-id]}]
  (-> (dissoc db ::drawing)
      (hide-drawing file-id)))

(defn- finish-lasso
  "Selects the strokes the closed lasso through `points` encloses. Original:
  YPg for the lasso."
  [db vk points]
  (if (< (count points) 2)
    (selection/set-selected-object-ids db vk #{})
    (selection/select-objects-in-path
     db vk (unipath/Unipath.fromPoints (clj->js (map (fn [{:keys [x y]}] #js {:x x :y y}) points)) true)
     :pred #(= :freehand (get-in % [:data :object-type])))))

(defn draw-finish
  "Adds the stroke, or with the lasso selects the strokes it encloses.
  Original: draw-finish."
  [db {:keys [file-id] :as vk}]
  (if-let [{:keys [points]} (::drawing db)]
    (let [db (-> (dissoc db ::drawing) (hide-drawing file-id))
          sec-type (flow/sub db :board.tool.state/active-sec-tool-type)]
      (cond
        (= :freehand/lasso sec-type) (finish-lasso db vk points)
        (< (count points) 2) db
        :else
        (let [index (get-in db [:items file-id :woc :object-index])
              data (assoc (stroke-data db file-id points)
                          :order (vindex/key-at-end (or index (vindex/empty-index))))
              stroke {:item-id (random-uuid) :parent-id file-id :item-type :object :created (transit/now) :data data}]
          (-> (upd/update-object db stroke)
              (undo/reg-checkpoint :operation :undo/add)
              (default-style/save-default-style [stroke])))))
    db))

(defn init-used-colors
  "Remembers the colors the board's pen and marker strokes use, for the
  toolbar's color row. Original: DPg."
  [db]
  (let [board-id (flow/sub db :items.state.select/item-id)
        by-type (group-by #(get-in % [:data :style :type])
                          (filter #(= :freehand (get-in % [:data :object-type]))
                                  (vals (flow/sub db :items.state/parent-children board-id))))
        colors #(set (map (fn [o] (or (get-in o [:data :style :color]) :default)) (by-type %)))]
    (update-in db [:items board-id :woc]
               #(-> % (assoc-in [:freehand/pen :used-colors] (colors :pen))
                    (assoc-in [:freehand/marker :used-colors] (colors :marker))))))

(flow/reg-event ::init-used-colors init-used-colors)

(flow/reg-sub ::used-colors
              ;; Original: FPg (the picker colors in use, or nil until gathered).
              (fn [db kind]
                (let [woc (flow/sub db :items.state/parent-woc (flow/sub db :items.state.select/item-id))]
                  (when-let [used (get-in woc [kind :used-colors])]
                    (filter (conj used (flow/sub db ::active-color kind)) board.simple-note.state/colors)))))

(flow/reg-event ::draw-start draw-start)
(flow/reg-event ::draw-move draw-move)
(flow/reg-event ::draw-finish draw-finish)
(flow/reg-event ::draw-cancel draw-cancel)

(defn- board-pos [vk ^js e]
  (flow/sub @flow/app-db ::viewport/window->board-pos vk {:x (.-pageX e) :y (.-pageY e)} :precise? true))

(defn start-drawing!
  "A press with the freehand tool."
  [vk ^js e]
  (when (zero? (.-button e))
    (let [listeners (atom nil)]
      (flow/dispatch-sync ::draw-start vk (board-pos vk e))
      (reset! listeners
              ;; Pointer events carry fractional positions; mouse events are whole pixels.
              {"pointermove" (fn [^js e] (flow/dispatch-sync ::draw-move vk (board-pos vk e)))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                             (flow/dispatch-sync ::draw-finish vk)))
               ;; A second finger cancels the stroke (ZPg).
               "touchstart" (fn [^js e]
                              (when (< 1 (.. e -touches -length))
                                (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                                (flow/dispatch-sync ::draw-cancel vk)))})
      (doseq [[t h] @listeners] (.addEventListener js/window t h))
      (.stopPropagation e)
      nil)))

(defmethod tool-views/tool-mouse-down :freehand/pen [_ vk e] (start-drawing! vk e))
(defmethod tool-views/tool-mouse-down :freehand/marker [_ vk e] (start-drawing! vk e))
;; TODO(port): erasing (o6 :freehand/eraser), which cuts the strokes with the
;; erased region (path subtraction and expandStroke, which geom/unipath.js
;; lacks).
(defmethod tool-views/tool-mouse-down :freehand/eraser [_ _ _] nil)

(defmethod tool-views/tool-mouse-down :freehand/lasso [_ vk e]
  ;; Pressing a selected object moves it with the selection; anywhere else
  ;; draws the lasso. Original: o6 for :freehand/lasso.
  (let [db @flow/app-db
        selected (flow/sub db :board.selection.state/selected-object-ids vk)]
    (if (and (seq selected) (some selected (flow/sub db :board.hover.state/hover-object-ids-set vk)))
      :default
      (start-drawing! vk e))))
