(ns board.freehand.state
  "The freehand drawing tool: each press-drag-release draws a stroke; the
  tool stays active until escape. Original: a6 and board.freehand.state
  (draw-start, draw-move, draw-finish; main.js:490290-490400).
  The pen, marker, eraser and lasso are secondary tools under the :freehand
  tool; the toolbar picks between them and sets the stroke's color and deco.
  The eraser is in board.freehand.state.eraser.
  A stroke is drawn at a constant width: the original takes no pointer pressure.
  With Detect shapes on, a stroke that is nearly a rectangle, ellipse, line or
  diamond becomes that shape (YPg with $Og and YOg)."
  (:require ["/geom/unipath.js" :as unipath]
            [board.freehand.state.eraser]
            [account.userevent.state :as userevent]
            [app.transit :as transit]
            [board.freehand.model :as model]
            [board.hover.state :as hover]
            [board.multiplayer.state :as mp]
            [board.object.state.default-style :as default-style]
            [board.object.state.upd :as upd]
            [board.placeholder.state :as placeholder]
            [board.selection.state :as selection]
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
              (fn [colors kind] (when (drawing-tools kind) colors))
              (fn [_] [:theme.state/picker-colors-ordered [:items.state.select/item-id]]))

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

(defn- stroke-kind
  "The kind of stroke a secondary freehand tool draws."
  [sec-type]
  (case sec-type :freehand/marker :marker :freehand/lasso :lasso :pen))

(defn- show-stroke
  "Shows the stroke being drawn as the placeholder object, in the colour and
  deco it started with. Original: OPg (sN with the :freehand renderer)."
  [db file-id {:keys [id path kind color deco]}]
  (let [data (model/preview-object-data path kind color deco (flow/sub db :theme.state/theme file-id))]
    (placeholder/update-placeholder-object db {:item-id id :parent-id file-id :item-type :object :data data}
                                           :visible? true)))

;; The stroke being drawn is shared as it grows (board.multiplayer.state/stroke-update!):
;; its last `shared-points` points, each message, with the index of the first: the
;; messages overlap, so one the server gathers with the next (two in a tick) loses
;; no point, while each stays small (~200 bytes) at up to 60 a second. (Further
;; behind, as those who only watch a crowded board hear it, a gap is drawn straight.)
(def ^:private shared-points 16)

(defn- r1 [n] (/ (js/Math.round (* 10 n)) 10))

(defn- share-stroke [db {:keys [id kind color deco points]}]
  (if (= :lasso kind)
    db
    (let [n (count points)
          from (max 0 (- n shared-points))]
      (mp/stroke-update! db {:id (str id) :kind kind :color color :deco deco :from from
                             :pts (mapv (fn [{:keys [x y]}] [(r1 x) (r1 y)]) (subvec points from))}))))

(defn draw-start
  "Starts a stroke at board point `pos`. Original: draw-start (RPg)."
  [db {:keys [file-id]} pos]
  ;; The stroke's style is the tool's as it starts: a move or the release after the tool
  ;; changed (Escape, another tool) draws on in it, as the original's placeholder does.
  (let [sec-type (flow/sub db :board.tool.state/active-sec-tool-type)
        drawing {:id (random-uuid)
                 :kind (stroke-kind sec-type)
                 :color (flow/sub db ::active-color sec-type)
                 :deco (when (= :freehand/pen sec-type) (flow/sub db ::active-deco sec-type))
                 :points [pos]
                 :path (unipath/Unipath.fromPoints (clj->js [pos]))}]
    (-> (assoc db ::drawing drawing)
        (show-stroke file-id drawing)
        (share-stroke drawing))))

(defn draw-move
  "Extends the stroke to `pos`: the last few points are smoothed (catmull-rom)
  as the line grows. Original: draw-move (UPg with TPg)."
  [db {:keys [file-id]} pos]
  (if-let [{:keys [^js path] :as drawing} (::drawing db)]
    (let [last-point (some-> path .-lastSegment .-point)
          moved? (or (nil? last-point) (not= (.-x last-point) (:x pos)) (not= (.-y last-point) (:y pos)))
          drawing (cond-> (update drawing :points conj pos)
                    moved? (assoc :path (.lineTo (.smooth path #js {:type "catmull-rom"
                                                                    :from (max (- (.-segmentCount path) 3) 0)})
                                                 (:x pos) (:y pos))))]
      (cond-> (assoc db ::drawing drawing)
        moved? (-> (show-stroke file-id drawing) (share-stroke drawing))))
    db))

(defn- freehand-object? [object] (= :freehand (get-in object [:data :object-type])))

(defn draw-finish
  "Adds the stroke, or selects the strokes the closed lasso encloses.
  Original: draw-finish (YPg)."
  [db {:keys [file-id] :as vk}]
  (if-let [{:keys [points kind id path color deco]} (::drawing db)]
    (let [db (-> (dissoc db ::drawing) (placeholder/update-placeholder-object nil) (mp/stroke-end!))]
      (cond
        (= :lasso kind)
        (selection/select-objects-in-path db vk (.withClosed ^js path true) :filter-f freehand-object?)

        (< (count points) 2) db

        :else
        (let [index (get-in db [:items file-id :woc :object-index])
              theme (flow/sub db :theme.state/theme file-id)
              shape (when (flow/sub db ::detect-shapes?) (model/detect-shape path))
              data (assoc (if shape
                            (model/shape-object-data shape kind color theme deco)
                            (model/stroke-object-data points kind color theme deco))
                          :order (vindex/key-at-end (or index (vindex/empty-index))))
              stroke {:item-id id :parent-id file-id :item-type :object :created (transit/now) :data data}]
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
                    (filter (conj used (flow/sub db ::active-color kind))
                            (flow/sub db :theme.state/picker-colors-ordered (flow/sub db :items.state.select/item-id)))))))

(flow/reg-event ::draw-start draw-start)
(flow/reg-event ::draw-move draw-move)
(flow/reg-event ::draw-finish draw-finish)

(defn start-drawing!
  "A press with the freehand tool."
  [vk ^js e]
  (when (zero? (.-button e))
    (let [listeners (atom nil)]
      (flow/dispatch-sync ::draw-start vk (viewport/event-board-pos vk e :precise? true))
      (reset! listeners
              ;; Pointer events carry fractional positions; mouse events are whole pixels.
              {"pointermove" (fn [^js e] (flow/dispatch-sync ::draw-move vk (viewport/event-board-pos vk e :precise? true)))
               "mouseup" (fn [^js e]
                           (when (zero? (.-button e))
                             (doseq [[t h] @listeners] (.removeEventListener js/window t h))
                             (flow/dispatch-sync ::draw-finish vk)))})
      (doseq [[t h] @listeners] (.addEventListener js/window t h))
      (.stopPropagation e)
      nil)))

(defmethod tool-views/tool-mouse-down :freehand/pen [_ vk e] (start-drawing! vk e))
(defmethod tool-views/tool-mouse-down :freehand/marker [_ vk e] (start-drawing! vk e))
;; A press on a selected stroke leaves the press to the surface, which moves the
;; selection; elsewhere the lasso starts. Original: o6 :freehand/lasso (KQm).
(defmethod tool-views/tool-mouse-down :freehand/lasso [_ vk e]
  (let [db @flow/app-db
        selected (flow/sub db :board.selection.state/selected-object-ids vk)]
    (if (and (seq selected)
             (some (comp selected :item-id) (hover/objects-at db (:file-id vk) (viewport/event-board-pos vk e :precise? true))))
      :default
      (start-drawing! vk e))))
;; The eraser is in board.freehand.state.eraser.
